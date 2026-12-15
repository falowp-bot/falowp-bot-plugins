package com.blr19c.falowp.bot.adapter.qq.expand

import com.blr19c.falowp.bot.adapter.qq.expand.model.QQKeyboard
import com.blr19c.falowp.bot.system.api.MessageDsl
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import tools.jackson.databind.JsonNode

/**
 * 在系统消息链的当前位置追加 QQ 官方消息
 */
fun SendMessage.Builder.qq(block: QQMessageBuilder.() -> Unit) = apply {
    adapter("QQ")
    block.invoke(QQMessageBuilder(this))
}

/**
 * 限定为 QQ 官方适配器收到的消息
 */
fun MessageMatch.Build.qq() = adapterId("QQ")

/**
 * 按 QQ 官方事件原文匹配，缺少原始事件的上下文不会触发
 */
fun MessageMatch.Build.qq(predicate: JsonNode.() -> Boolean) = adapter("QQ", JsonNode::class, predicate)

/**
 * QQ 平台消息扩展，发送时沿用外层会话和引用设置
 */
@MessageDsl
class QQMessageBuilder internal constructor(private val builder: SendMessage.Builder) {
    /**
     * Markdown 消息可以同时携带内嵌键盘
     */
    @Suppress("unused")
    fun markdown(content: String, keyboard: QQKeyboard? = null, forceVerifyImageResource: Boolean = false) {
        require(content.isNotBlank()) { "Markdown 内容不能为空" }
        builder.append(QQMarkdownMessage(content, keyboard, forceVerifyImageResource))
    }
}

/**
 * 复制键盘数据，避免构建后修改原始 JSON 影响发送内容
 */
internal class QQMarkdownMessage(
    val content: String,
    keyboard: QQKeyboard?,
    val forceVerifyImageResource: Boolean
) : SendMessage {
    val keyboard = keyboard?.copy(content = keyboard.content?.deepCopy())
}
