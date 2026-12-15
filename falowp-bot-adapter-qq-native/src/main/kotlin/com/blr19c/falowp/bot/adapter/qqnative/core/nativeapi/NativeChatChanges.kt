package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import tools.jackson.databind.JsonNode
import java.util.UUID

/**
 * 只为发生变化的会话生成刷新标识，管理台通过已有的状态请求接收变化
 * 标识不包含消息正文和消息 ID，切换账号时随运行时销毁
 */
internal class NativeChatChanges {
    private val versions = linkedMapOf<String, String>()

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
        for (key in changed) {
            versions.remove(key)
            versions[key] = UUID.randomUUID().toString()
            if (versions.size > 128) versions.remove(versions.keys.first())
        }
    }

    @Synchronized
    fun snapshot(): Map<String, String> = versions.toMap()
}
