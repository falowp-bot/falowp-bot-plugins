package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * 只为发生变化的会话生成刷新标识，管理台通过已有的状态请求接收变化
 * 标识不包含消息正文和消息 ID，切换账号时随运行时销毁
 */
internal class NativeChatChanges {
    private val versions = linkedMapOf<String, String>()
    private val removed = linkedSetOf<Triple<Int, String, String>>()

    @Synchronized
    fun update(rows: List<JsonNode>) {
        val changed = rows.mapNotNull { row ->
            val kind = when (row.i("chatType")) {
                1 -> "friends"
                2 -> "groups"
                else -> return@mapNotNull null
            }
            val id = row.s("peerUin").takeIf { (it.toLongOrNull() ?: 0) > 0 } ?: when {
                kind == "groups" -> row.s("peerUid")
                row.s("senderUid") == row.s("peerUid") -> row.s("senderUin")
                else -> return@mapNotNull null
            }
            if ((id.toLongOrNull() ?: 0) > 0) "$kind/$id" else null
        }.toSet()
        for (key in changed) refresh(key, false)
    }

    /**
     * 删除可能涉及已翻过的旧页，单独更新整段历史的版本
     */
    @Synchronized
    fun invalidate(target: QQNativeConversation) {
        val kind = if (target is QQNativeConversation.Group) "groups" else "friends"
        refresh("$kind/${target.id}", true)
    }

    /**
     * 最近会话摘要可能晚于消息列表更新，仅跳过已回读确认删除的同一条消息
     */
    @Synchronized
    fun removed(peer: Peer, id: String) {
        removed.add(Triple(peer.chatType, peer.peerUid, id))
        if (removed.size > 128) removed.remove(removed.first())
    }

    @Synchronized
    fun stale(row: JsonNode) = Triple(row.i("chatType"), row.s("peerUid"), row.s("msgId")) in removed

    private fun refresh(key: String, reset: Boolean) {
        val previous = versions.remove(key)?.substringBefore(':').orEmpty()
        val generation = if (reset) UUID.randomUUID().toString() else previous
        versions[key] = "$generation:${UUID.randomUUID()}"
        if (versions.size > 128) versions.remove(versions.keys.first())
    }

    @Synchronized
    fun snapshot(): Map<String, String> = versions.toMap()
}
