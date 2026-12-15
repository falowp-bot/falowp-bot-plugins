package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.system.Log
import tools.jackson.databind.JsonNode

/**
 * 仅本地存储模式输出消息和通知摘要，避免共享数据库模式下在日志中保留聊天记录
 */
internal object NativeMessageLog : Log {

    /**
     * 消息去重后、媒体解析前记录接收信息
     */
    fun received(accountId: String, row: JsonNode) {
        if (NativeStorage.current.shared || !log().isInfoEnabled) return
        log().info(
            "QQNative-接收到消息 账号={} 类型={} 会话={} 发送者={} 消息={}",
            accountId, conversation(row.i("chatType")), row.s("peerUin").ifBlank { row.s("peerUid") },
            row.s("senderUin").ifBlank { row.s("senderUid") },
            row.s("msgId")
        )
    }

    /**
     * 仅在原生发送回执确认后记录成功
     */
    fun sent(accountId: String, row: JsonNode) {
        if (NativeStorage.current.shared || !log().isInfoEnabled) return
        log().info(
            "QQNative-消息发送成功 账号={} 类型={} 会话={} 消息={}",
            accountId, conversation(row.i("chatType")), row.s("peerUin").ifBlank { row.s("peerUid") },
            row.s("msgId")
        )
    }

    /**
     * 通知只记录定位信息，输入状态使用 DEBUG 级别
     */
    fun notice(accountId: String, data: JsonNode) {
        if (NativeStorage.current.shared) return
        val format = "QQNative-收到通知 账号={} 类型={} 会话={} 操作者={} 成员={}"
        val arguments = arrayOf(accountId, data.s("kind"), data.s("target"), data.s("actor"), data.s("member"))
        if (data.s("kind") == "inputStatus") log().debug(format, *arguments) else log().info(format, *arguments)
    }

    private fun conversation(type: Int) = if (type == 2) "群聊" else "私聊"
}
