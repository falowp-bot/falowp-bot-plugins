package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.config

/**
 * 内置聊天和外部消息事件共用的触发范围
 */
internal object AiMessageMode {
    fun accepts(message: ReceiveMessage): Boolean = accepts(message.atMe())

    fun accepts(atMe: Boolean): Boolean = when (config("bot.plugin.ai.messageMode").toJsonNode().asString("mention")) {
        "all" -> true
        "mention" -> atMe
        else -> throw IllegalArgumentException("AI消息模式必须是all或mention")
    }
}
