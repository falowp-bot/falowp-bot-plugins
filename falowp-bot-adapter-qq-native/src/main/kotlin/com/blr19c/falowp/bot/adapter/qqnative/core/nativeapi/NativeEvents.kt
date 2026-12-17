package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.history.*
import com.blr19c.falowp.bot.system.Log
import kotlinx.coroutines.CancellationException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import java.security.MessageDigest

/**
 * 保存并解析原生消息回调，将消息与通知分发给适配器
 */
internal class NativeEvents(
    private val account: JsonNode,
    private val contacts: NativeContacts,
    private val messages: NativeMessages,
    private val archive: MessageHistory = MemoryMessageHistory(),
    private val onMessage: (JsonNode) -> Unit,
    private val onNotice: (JsonNode) -> Unit,
    private val needsNoticeDetails: (String) -> Boolean = { true }
) : Log {
    private val history = linkedMapOf<HistoryKey, JsonNode?>()
    private val notices = linkedSetOf<String>()
    private val notifications =
        NativeNotifications(contacts) { key, data -> notice(key, data, "native") }
    private val transitions = linkedMapOf<String, Pair<String, Long>>()
    private suspend fun notice(key: String, data: JsonNode, origin: String = "gray") {
        if (data.s("actor").isBlank() || data.s("target").isBlank() || !notices.add(key)) return
        if (notices.size > 8192) notices.remove(notices.first())
        if (data.s("kind") in listOf("join", "leave")) {
            val identity = "${data.s("kind")}/${data.s("target")}/${data.s("member")}"
            val time = System.currentTimeMillis()
            transitions[identity]?.let { [previous, at] -> if (previous != origin && time - at < 10_000) return }
            transitions.remove(identity)
            transitions[identity] = origin to time
            if (transitions.size > 8192) transitions.remove(transitions.keys.first())
        }
        NativeMessageLog.notice(account.s("id"), data)
        if (!needsNoticeDetails(data.s("kind"))) {
            onNotice(data)
            return
        }
        val enriched = data.deepCopy() as ObjectNode
        val group = data.s("target").takeIf { data.s("source") == "group" }
        if (group != null && data.s("kind") in listOf("groupEssence", "messageReaction")) {
            val original = originalMessage(group, enriched)
            if (original != null) {
                enriched.set("message", original)
                enriched.put("messageId", original.s("id"))
                if (data.s("kind") == "groupEssence" && data.s("member") in listOf("", "0"))
                    enriched.put("member", original.s("sender"))
            }
        }
        val actor = contacts.profile(data.s("actor"), group, data.s("actorName"))
        enriched.set("actorInfo", actor)
        if (enriched.s("member").isNotBlank()) enriched.set(
            "memberInfo",
            if (enriched.s("member") == data.s("actor")) actor
            else contacts.profile(enriched.s("member"), group, data.s("memberName"))
        )
        onNotice(enriched)
    }

    /**
     * 表情回应和精华通知仅携带序列号，优先复用已解析的群消息
     */
    private suspend fun originalMessage(group: String, notice: ObjectNode): JsonNode? {
        val sequence = notice.s("sequence")
        if (sequence.isBlank()) return null
        history.values.firstOrNull {
            it != null && it.s("target") == group && it.s("source") == "group" && it.s("seq") == sequence
        }?.let { return it }
        return try {
            val reply = messages.bridge.msg("getSingleMsg", Peer(2, group), sequence)
            val row = reply.list("msgList").firstOrNull {
                it.s("msgSeq") == sequence && it.i("chatType") == 2 && it.s("peerUid") == group
            } ?: return null
            notice.put("messageId", row.s("msgId"))
            archived(HistoryKey(account.s("id"), 2, group, row.s("msgId")))
                ?: row.takeIf { it.list("elements").isNotEmpty() }?.let { messages.decode(it) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            log().warn("QQNative 通知消息原文查询失败，保留基本信息，原因={}", error.javaClass.simpleName)
            null
        }
    }

    /**
     * 接收其他成员入群或退群的原生回调；即使没有会话灰条提示也能生成事件
     */
    suspend fun system(bytes: ByteArray) {
        notifications.system(bytes)
        val head = Wire.b(bytes, 2)
        val type = Wire.u(head, 1).toInt()
        if (type !in listOf(33, 34)) return
        val change = Wire.b(Wire.b(bytes, 3), 2)
        val group = Wire.u(change, 1).toString()
        if (group == "0") return
        val reason = Wire.u(change, 4).toInt()
        val memberUid =
            Wire.s(change, 3).ifBlank { if (type == 34 && reason in listOf(3, 129)) account.s("uid") else "" }
        if (memberUid.isBlank()) return
        val member = contacts.uin(memberUid)
        val operator = Wire.b(change, 5)
        val parsed = if (operator.firstOrNull() == 10.toByte()) runCatching {
            Wire.s(
                Wire.b(operator, 1),
                1
            )
        }.getOrDefault("") else ""
        val operatorUid =
            parsed.ifBlank { text(operator).takeIf { it.matches(Regex("(u_[A-Za-z0-9_-]+|[0-9]+)")) }.orEmpty() }
        val actor = operatorUid.takeIf { it.isNotBlank() }?.let { contacts.uin(it) }
            ?: if (type == 34 && reason == 130) member else "0"
        val action = if (type == 33) if (reason == 131) "invite" else "approve" else when (reason) {
            130 -> "leave"
            3 -> "kick_me"
            129 -> "disband"
            else -> if (member == account.s("id")) "kick_me" else "kick"
        }
        val key = "system/" + MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        notice(
            key, j(
                obj(
                    "kind" to if (type == 33) "join" else "leave", "source" to "group", "target" to group,
                    "actor" to actor, "member" to member, "action" to action
                )
            ), "system"
        )
    }

    suspend fun request(kind: String, row: JsonNode) {
        val data = if (kind == "friendRequest") {
            if (!row.pendingFriend()) return
            val actor = contacts.uin(row.s("friendUin").ifEmpty { row.s("friendUid") })
            j(
                obj(
                    "kind" to kind,
                    "source" to "private",
                    "actor" to actor,
                    "target" to actor,
                    "flag" to row.s("reqTime").ifEmpty { row.s("reqId") },
                    "comment" to row.s("extWords").ifEmpty { row.s("extMsg") })
            )
        } else {
            val invite = row.i("type") == 1
            if (!row.pendingGroup()) return
            val applicant = row.path(if (invite) "user2" else "user1")
            j(
                obj(
                    "kind" to kind,
                    "source" to "group",
                    "target" to row.path("group").s("groupCode"),
                    "flag" to row.s("seq"),
                    "actor" to contacts.uin(applicant.s("uin").ifEmpty { applicant.s("uid") }),
                    "action" to if (invite) "invite" else "add",
                    "comment" to row.s("postscript")
                )
            )
        }
        notice(listOf(kind, data.s("target"), data.s("actor"), data.s("flag")).joinToString("/"), data)
    }

    suspend fun callback(name: String, args: List<JsonNode>, key: String) {
        when (name) {
            "onInputStatusPush" -> args.firstOrNull()?.let { notifications.input(it, key) }
            "onMemberInfoChange" -> if (args.size >= 3) notifications.members(args[0].asString(), args[2])
        }
    }

    /**
     * 和原生回调串行执行。保留去重标识，避免后续状态更新再次触发消息处理
     */
    suspend fun clear(scope: HistoryScope) {
        archive.clear(scope)
        history.replaceAll { key, value -> if (key in scope) null else value }
    }

    suspend fun receive(row: JsonNode, updatesOnly: Boolean) {
        if (row.i("chatType") !in listOf(1, 2) || row.s("msgId").isBlank()) return
        val key = "${row.i("chatType")}/${row.s("peerUid")}/${row.s("msgId")}"
        val storageKey = HistoryKey(account.s("id"), row.i("chatType"), row.s("peerUid"), row.s("msgId"))
        val revoked = row.list("elements").any { it.path("grayTipElement").hasValue("revokeElement") }
        //先保存NTQQ原始消息，再解析内容或下载媒体，保留尚未支持的消息元素
        if (!revoked && !history.containsKey(storageKey) && row.list("elements").isNotEmpty()) {
            archive.put(storageKey, j(obj("raw" to row)))
        }
        notifications.message(row, key, updatesOnly)
        for (e in row.list("elements")) {
            if (e.hasValue("grayTipElement")) {
                val gray = e.path("grayTipElement")
                val original = if (gray.hasValue("revokeElement")) history[storageKey] ?: archived(storageKey) else null
                gray(row, gray, original)?.let { notice("${it.s("kind")}/$key", it) }
            }
        }
        //撤回通知的灰条不能覆盖已保存的消息原文
        if (revoked) return
        val own = row.s("senderUid") == account.s("uid") || row.s("senderUin") == account.s("id")
        if (history.containsKey(storageKey) || (updatesOnly && !(own && row.i("sendStatus") in listOf(
                2,
                3
            ))) || row.list("elements").isEmpty()
        ) return
        if (!own) NativeMessageLog.received(account.s("id"), row)
        val data = messages.decode(row)
        if (data.list("parts").isNotEmpty() && data.s("target").isNotBlank() && data.s("sender").isNotBlank()) {
            history[storageKey] = data
            if (history.size > 8192) history.remove(history.keys.first())
            //持久化可重新解析的附件索引，读取时绑定当前会话
            try {
                archive.put(storageKey, j(obj("raw" to row, "decoded" to data)))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                log().error("QQNative 解析结果写入失败，保留此前保存的原始回调和当前内存记录", error)
            }
            if (!own) onMessage(data)
        }
    }

    private suspend fun archived(key: HistoryKey): JsonNode? = try {
        archive.get(key)?.let { stored ->
            when {
                stored.hasValue("decoded") -> stored.path("decoded")
                stored.hasValue("raw") -> messages.decode(stored.path("raw")).takeIf { it.list("parts").isNotEmpty() }
                else -> null
            }
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        log().error("QQNative 消息记录读取失败", error)
        null
    }

    private suspend fun gray(row: JsonNode, gray: JsonNode, original: JsonNode?): JsonNode? {
        val group = row.i("chatType") == 2
        val target =
            if (group) row.s("peerUid") else contacts.uin(row.s("peerUin").takeIf { it.isNotBlank() && it != "0" }
                ?: row.s("peerUid"))
        val base = obj("source" to if (group) "group" else "private", "target" to target)
        if (gray.hasValue("revokeElement")) {
            val revoke = gray.path("revokeElement")
            val actor = contacts.uin(
                revoke.s("operatorUid")
                    .ifBlank { if (revoke.path("isSelfOperate").asBoolean(false)) account.s("id") else "0" })
            val message = original ?: j(
                base + obj(
                    "id" to row.s("msgId"),
                    "seq" to row.s("msgSeq"),
                    "time" to row.s("msgTime"),
                    "peerUid" to row.s("peerUid"),
                    "sender" to contacts.uin(row.s("senderUin").takeIf { it.isNotBlank() && it != "0" }
                        ?: row.s("senderUid")),
                    "nickname" to row.s("sendNickName"),
                    "role" to 0,
                    "parts" to emptyList<Any>(),
                    "contentAvailable" to false))
            return j(
                base + obj(
                    "kind" to "withdraw",
                    "actor" to actor,
                    "actorName" to revoke.s("operatorMemRemark").ifBlank { revoke.s("operatorNick") },
                    "original" to message
                )
            )
        }
        val g = gray.path("groupElement")
        if (group && g.i("type") in listOf(1, 3)) {
            val add = g.path("memberAdd")
            val show = add.path("showType").asInt(-1)
            if (g.i("type") == 1 && show == 8) return null // 已是群成员，不重复生成入群事件
            val [memberUid, actorUid] = if (g.i("type") == 1) when (show) {
                0 -> add.path("otherAdd").s("uid") to g.s("adminUid")
                1 -> account.s("uid") to g.s("adminUid")
                2 -> add.path("otherAddByOtherQRCode").path("invited").s("uid") to add.path("otherAddByOtherQRCode")
                    .path("inviter").s("uid")

                3 -> add.path("otherAddByYourQRCode").s("uid") to account.s("uid")
                4 -> account.s("uid") to add.path("youAddByOtherQRCode").s("uid")
                5 -> add.path("otherInviteOther").path("invited").s("uid") to add.path("otherInviteOther")
                    .path("inviter").s("uid")

                6 -> account.s("uid") to add.path("otherInviteYou").s("uid")
                7 -> add.path("youInviteOther").s("uid") to account.s("uid")
                else -> g.s("memberUid") to g.s("adminUid")
            } else g.s("memberUid") to g.s("adminUid")
            val member = contacts.uin(memberUid.ifBlank { g.s("memberUid") })
            if (member.isBlank()) return null
            val operator = actorUid.ifBlank { g.s("adminUid") }
            val actor = if (operator.isNotBlank()) contacts.uin(operator) else if (g.i("type") == 3) member else "0"
            val action = if (g.i("type") == 1) if (show in 5..7) "invite" else "approve"
            else if (actor == member) "leave" else if (member == account.s("id")) "kick_me" else "kick"
            return j(
                base + obj(
                    "actor" to actor, "member" to member, "kind" to if (g.i("type") == 1) "join" else "leave",
                    "action" to action, "actorName" to g.s("adminNick"), "memberName" to g.s("memberNick")
                )
            )
        }
        val tip = gray.path("jsonGrayTipElement")
        if (tip.s("busiId") !in listOf("1061", "5143")) return null
        val params = tip.path("xmlToJsonParam").path("templParam").mapEntries().toMap()
        var ids = listOf(params["uin_str1"]?.asString().orEmpty(), params["uin_str2"]?.asString().orEmpty())
        if (ids.any { it.isBlank() }) ids = runCatching {
            mapper.readTree(tip.s("jsonStr")).list("items").map { it.s("uid") }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        if (ids.size != 2) return null
        return j(base + obj("kind" to "nudge", "actor" to contacts.uin(ids[0]), "member" to contacts.uin(ids[1])))
    }
}

/**
 * 判断好友申请是否待处理
 */
internal fun JsonNode.pendingFriend() =
    !path("isInitiator").asBoolean(false) && !path("isDecide").asBoolean(false) &&
            (!hasValue("reqType") || i("reqType") == 1)

/**
 * 判断加群申请是否待处理
 */
internal fun JsonNode.pendingGroup() = i("status") == 1 && i("type") in listOf(1, 5, 7)
