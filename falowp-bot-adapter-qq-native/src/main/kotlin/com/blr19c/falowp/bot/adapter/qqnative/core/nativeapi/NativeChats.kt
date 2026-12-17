package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.history.HistoryScope
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessageReceipt
import tools.jackson.databind.JsonNode
import java.nio.file.Path

/**
 * 按会话校验原生消息的读取和管理操作，浏览记录时不下载媒体
 */
internal class NativeChats(
    private val bridge: NativeBridge,
    private val contacts: NativeContacts,
    private val account: JsonNode,
    private val media: NativeMedia,
    private val requests: NativeRequestQueue,
    private val checkActive: () -> Unit,
    private val changes: NativeChatChanges,
    private val clearArchive: suspend (HistoryScope, () -> Unit) -> Unit
) {
    private suspend fun <T> request(block: suspend () -> T): T = requests.execute {
        checkActive()
        block()
    }

    suspend fun recent(): JsonNode = request {
        val result = bridge.invoke("recent", "getRecentContactListSnapShot", 100)
        val rows = result.path("info").path("changedList")
        check(rows.isArray)
        j(rows.mapNotNull { row ->
            if (changes.stale(row)) return@mapNotNull null
            val group = when (row.i("chatType")) {
                1 -> false
                2 -> true
                else -> return@mapNotNull null
            }
            val id = row.s("peerUin").takeIf { (it.toLongOrNull() ?: 0) > 0 }
                ?: row.s("peerUid").takeIf { group && (it.toLongOrNull() ?: 0) > 0 } ?: return@mapNotNull null
            val preview = row.list("abstractContent").joinToString("") { it.s("content") }
            obj(
                "id" to id, "kind" to if (group) "groups" else "friends",
                "time" to row.l("msgTime"), "preview" to preview.take(120),
                "sender" to senderName(row), "unread" to maxOf(0, row.i("unreadCnt"), row.i("unreadCount"))
            )
        })
    }

    private suspend fun peer(target: QQNativeConversation): Peer {
        val group = target is QQNativeConversation.Group
        val id = target.id
        val allowed = if (group) id in contacts.groups() else contacts.isFriend(id, false)
        if (!allowed) throw SecurityException()
        return if (group) Peer(2, id) else Peer(1, contacts.uid(id))
    }

    private suspend fun page(bound: Peer, before: String, strict: Boolean = false): List<JsonNode> {
        val peer = obj("chatType" to bound.chatType, "peerUid" to bound.peerUid, "guildId" to "", "privilegeFlag" to 0)
        val result = bridge.msg("getMsgs", peer, before, 30, true)
        return records(result).filter {
            val valid = it.belongsTo(bound) && it.s("msgId").isNotBlank()
            if (strict) check(valid)
            valid && it.s("msgId") != before
        }.distinctBy { it.s("msgId") }.sortedWith(compareBy({ it.l("msgTime") }, { it.l("msgSeq") }))
    }

    private fun records(result: JsonNode): List<JsonNode> {
        if (result.has("errCode") || result.path("result").isNumber) checkResult(result, "查询记录")
        check(result.path("msgList").isArray)
        return result.list("msgList")
    }

    suspend fun messages(target: QQNativeConversation, before: String): JsonNode = request {
        j(page(peer(target), before).map { row ->
            val sender = row.s("senderUin")
            val own = row.isOwn()
            obj(
                "id" to row.s("msgId"), "time" to row.l("msgTime"), "own" to own,
                "sender" to if (own) account.s("id") else sender, "name" to senderName(row),
                "parts" to row.list("elements").mapIndexed(::part)
            )
        })
    }

    private fun JsonNode.isOwn() = s("senderUin") == account.s("id") ||
            (s("senderUid").isNotEmpty() && s("senderUid") == account.s("uid"))

    private suspend fun lookup(bound: Peer, id: String): JsonNode? {
        val rows = records(bridge.msg("getMsgsByMsgId", bound, listOf(id)))
        if (rows.isEmpty()) return null
        return rows.singleOrNull()?.takeIf { it.belongsTo(bound) && it.s("msgId") == id } ?: throw SecurityException()
    }

    private suspend fun locate(target: QQNativeConversation, id: String): JsonNode = request {
        lookup(peer(target), id) ?: throw SecurityException()
    }

    /**
     * 删除单条记录前核对消息归属，清空会话前核对用户确认时的末条消息。
     * 原生写操作不重试，独立回读验证结果，不使用撤回或漫游清理接口
     */
    suspend fun deleteRecords(
        target: QQNativeConversation, id: String, clear: Boolean, authorize: () -> Unit
    ): RecordResult = request {
        val bound = peer(target)
        val exists = if (clear) {
            page(bound, "0", strict = true).lastOrNull()?.s("msgId") == id
        } else lookup(bound, id) != null
        if (!exists) return@request RecordResult.CHANGED
        checkActive()
        authorize()
        var unsupported = false
        try {
            val result = if (clear) bridge.msg("clearMsgRecords", bound)
            else bridge.msg("deleteMsg", bound, listOf(id))
            unsupported = result.path("unsupported").asBoolean(false)
            if (unsupported) return@request RecordResult.UNSUPPORTED
            if (!result.isNull) {
                when {
                    result.isNumber -> check(result.asInt() == 0)
                    result.isBoolean -> check(result.asBoolean())
                    else -> checkResult(result, "删除记录")
                }
            }
            val removed = if (clear) page(bound, "0", strict = true).isEmpty() else lookup(bound, id) == null
            if (!removed) return@request RecordResult.UNCONFIRMED
            changes.removed(bound, id)
            RecordResult.REMOVED
        } finally {
            if (!unsupported) changes.invalidate(target)
        }
    }

    /**
     * 仅清理适配器保存的原文，不调用 NTQQ 消息删除接口
     */
    suspend fun clearOriginals(target: QQNativeConversation, authorize: () -> Unit) {
        val (chatType, peerUid) = request { peer(target) }
        clearArchive(HistoryScope(account.s("id"), chatType, peerUid), authorize)
    }

    /**
     * 根据原生消息回执定位引用和撤回目标
     */
    suspend fun reference(target: QQNativeConversation, id: String, ownOnly: Boolean = false): QQNativeMessage {
        val row = locate(target, id)
        if (ownOnly && !row.isOwn()) throw SecurityException()
        val sender = if (row.isOwn()) account.s("id") else row.s("senderUin")
        val receipt = QQNativeMessageReceipt(id, row.s("msgSeq"), row.s("msgTime"), sender)
        return QQNativeMessage(target, row.s("peerUid"), receipt, senderName(row), 0, emptyList(), false)
    }

    private fun senderName(row: JsonNode) = row.s("sendMemberName").ifBlank { row.s("sendNickName") }

    private fun JsonNode.belongsTo(peer: Peer) = i("chatType") == peer.chatType && s("peerUid") == peer.peerUid

    private enum class Attachment(val field: String) {
        IMAGE("picElement"), VOICE("pttElement"), VIDEO("videoElement"), FILE("fileElement")
    }

    private fun JsonNode.attachment() = Attachment.entries.firstOrNull { path(it.field).isObject }

    private fun part(index: Int, element: JsonNode): Map<String, Any?> {
        val type = element.attachment()
        if (type != null) {
            val data = element.path(type.field)
            return obj(
                "index" to index, "type" to type.name.lowercase(), "size" to data.l("fileSize"),
                "name" to data.s("fileName").substringAfterLast('/').substringAfterLast('\\').take(180),
                "duration" to maxOf(data.i("duration"), data.i("fileTime")),
                "width" to maxOf(data.i("picWidth"), data.i("fileWidth")),
                "height" to maxOf(data.i("picHeight"), data.i("fileHeight"))
            )
        }
        val text = when {
            element.hasValue("textElement") -> element.path("textElement").s("content")
            element.hasValue("faceElement") -> element.path("faceElement").s("faceText").ifBlank { "[表情]" }
            element.hasValue("marketFaceElement") -> "[表情]"
            element.hasValue("replyElement") -> "[引用] "
            element.hasValue("multiForwardMsgElement") -> "[聊天记录]"
            element.hasValue("arkElement") -> "[分享]"
            element.hasValue("grayTipElement") -> "[系统提示]"
            else -> "[其他消息]"
        }
        return obj("type" to "text", "text" to text.take(10000))
    }

    /**
     * 用当前会话重新定位原始消息和元素。下载不占用请求队列，避免大文件阻塞收发
     */
    suspend fun download(target: QQNativeConversation, message: String, index: Int, kind: String, limit: Long): Path {
        val row = locate(target, message)
        val element = row.list("elements").getOrNull(index) ?: throw SecurityException()
        val type = element.attachment() ?: throw SecurityException()
        if (kind != type.name.lowercase()) throw SecurityException()
        val data = element.path(type.field)
        require(data.l("fileSize") in 0..limit)
        checkActive()
        val path = media.read(media.locator(row, element, data))
        checkActive()
        return path
    }

    suspend fun voice(path: Path): ByteArray = media.voiceWave(path)
}

internal enum class RecordResult { REMOVED, CHANGED, UNSUPPORTED, UNCONFIRMED }
