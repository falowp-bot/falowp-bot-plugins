package com.blr19c.falowp.bot.plugins.repeat.service

import com.blr19c.falowp.bot.system.api.EmojiSendMessage
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import java.security.MessageDigest
import java.util.*

/**
 * 支持文本、提及、图片及表情的复读内容构建
 */
internal object RepeatContent {

    /**
     * 校验消息并组合内容摘要，不支持的消息返回 null
     */
    suspend fun message(received: ReceiveMessage): RepeatMessage<SendMessageChain>? {
        val content = received.content
        if (!content.hasMessageContent() || content.message.length > 4000 || content.image.size > 3 ||
            content.at.size > 20 || content.emoji.size > 20 || content.voice != null || content.video != null ||
            content.file.isNotEmpty() || content.share.isNotEmpty()
        ) return null
        if (received.adapter.id == "QQNative") return QQNativeRepeat.message(received.adapter.data)
        val images = content.image.map { it.contentKey() }
        val fields = buildList {
            addAll(listOf("message", content.message, content.at.size.toString()))
            content.at.mapTo(this) { it.id }
            addAll(listOf(content.emoji.size.toString()))
            content.emoji.flatMapTo(this) { listOf(it.id, it.type, it.display) }
            addAll(listOf(images.size.toString()))
            addAll(images)
        }
        val message = SendMessage.builder()
            .at(content.at.map { it.id })
            .text(content.message)
            .image(content.image)
            .emoji(content.emoji.map { EmojiSendMessage(it.id, it.type, it.display) })
            .build()
        return RepeatMessage(signature(fields), message)
    }

    /**
     * 创建戳一戳内容，摘要与普通消息分开
     */
    fun nudge(target: String): RepeatMessage<SendMessageChain> {
        return RepeatMessage(signature(listOf("nudge", target)), SendMessage.builder().nudge(target).build())
    }

    /**
     * 以长度前缀区分各字段，避免字段拼接歧义
     */
    fun signature(fields: List<String>): String {
        return digest(fields.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8))
    }

    /**
     * 计算内容的SHA-256摘要
     */
    private fun digest(bytes: ByteArray): String {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}
