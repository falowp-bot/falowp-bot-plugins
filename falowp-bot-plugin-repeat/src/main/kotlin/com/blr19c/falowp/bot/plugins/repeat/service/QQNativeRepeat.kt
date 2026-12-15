package com.blr19c.falowp.bot.plugins.repeat.service

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.marketFaceMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMediaType
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeReceivedPart
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain

/**
 * 直接复用当前QQ消息的原始元素，不查询历史记录或使用指令匹配后的文本
 */
internal object QQNativeRepeat {

    /**
     * 按接收顺序生成摘要和消息链，引用不属于正文，不转发全体提醒
     */
    suspend fun message(data: Any): RepeatMessage<SendMessageChain>? {
        val original = data as? QQNativeMessage ?: return null
        if (!original.contentAvailable) return null
        val builder = SendMessage.builder()
        val fields = mutableListOf<String>()
        var length = 0
        for (part in original.parts) {
            when (part) {
                is QQNativeReceivedPart.Text -> {
                    length += part.value.length
                    if (length > 4000) return null
                    fields.addAll(listOf("text", part.value))
                    builder.text(part.value)
                }

                is QQNativeReceivedPart.Mention -> {
                    if (part.id.isBlank() || part.id == "all") return null
                    fields.addAll(listOf("at", part.id))
                    builder.at(part.id)
                }

                is QQNativeReceivedPart.Emoji -> {
                    fields.addAll(listOf("emoji", part.id, part.style, part.name))
                    builder.emoji(part.id, part.style, part.name)
                }

                is QQNativeReceivedPart.MarketFace -> {
                    val packageId = part.packageId.toLongOrNull() ?: return null
                    fields.addAll(listOf("marketFace", part.id, part.packageId))
                    builder.marketFaceMessage(part.id, packageId, part.key, part.name)
                }

                is QQNativeReceivedPart.Attachment -> {
                    if (part.type != QQNativeMediaType.IMAGE) return null
                    fields.addAll(listOf("image", part.resource.contentKey()))
                    builder.image(part.resource)
                }

                is QQNativeReceivedPart.Reply -> continue
                is QQNativeReceivedPart.Share, is QQNativeReceivedPart.Unavailable -> return null
            }
        }
        if (fields.isEmpty()) return null
        return RepeatMessage(RepeatContent.signature(fields), builder.build())
    }
}
