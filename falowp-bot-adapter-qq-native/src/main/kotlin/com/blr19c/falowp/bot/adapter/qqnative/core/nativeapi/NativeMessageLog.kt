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
            "QQNative-接收到消息 账号={} 类型={} 会话={} 发送者={} 昵称={} 消息={} 内容={}",
            accountId, conversation(row.i("chatType")), row.s("peerUin").ifBlank { row.s("peerUid") },
            row.s("senderUin").ifBlank { row.s("senderUid") },
            singleLine(row.s("sendMemberName").ifBlank { row.s("sendNickName") }), row.s("msgId"), summary(row)
        )
    }

    /**
     * 仅在原生发送回执确认后记录成功
     */
    fun sent(accountId: String, row: JsonNode) {
        if (NativeStorage.current.shared || !log().isInfoEnabled) return
        log().info(
            "QQNative-消息发送成功 账号={} 类型={} 会话={} 消息={} 内容={}",
            accountId, conversation(row.i("chatType")), row.s("peerUin").ifBlank { row.s("peerUid") },
            row.s("msgId"), summary(row)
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

    private fun summary(row: JsonNode): String = singleLine(buildString {
        for (element in row.path("elements")) {
            if (length >= 512) break
            append(
                when {
                    element.hasValue("textElement") -> element.path("textElement").s("content").take(512)
                    element.hasValue("picElement") -> "[图片]"
                    element.hasValue("pttElement") -> "[语音]"
                    element.hasValue("videoElement") -> "[视频]"
                    element.hasValue("fileElement") -> "[文件]"
                    element.hasValue("replyElement") -> "[引用]"
                    element.hasValue("faceElement") -> "[表情]"
                    element.hasValue("marketFaceElement") -> "[商城表情]"
                    element.hasValue("arkElement") -> "[卡片]"
                    element.hasValue("multiForwardMsgElement") -> "[合并转发]"
                    else -> "[消息段:${element.i("elementType")}]"
                }
            )
        }
    })

    private fun singleLine(value: String): String = buildString {
        for (char in value.take(512)) {
            append(
                when (char) {
                    '\n' -> "\\n"
                    '\r' -> "\\r"
                    '\t' -> "\\t"
                    else -> if (char.isISOControl()) "?" else char.toString()
                }
            )
        }
        if (value.length > 512) append('…')
    }
}
