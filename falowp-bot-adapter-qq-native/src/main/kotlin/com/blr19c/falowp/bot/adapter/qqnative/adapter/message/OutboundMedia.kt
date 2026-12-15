package com.blr19c.falowp.bot.adapter.qqnative.adapter.message

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeOutgoingPart
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.resource.MediaResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * 在实际发送时解析资源，由来源负责清理缓存
 */
internal object OutboundMedia {
    suspend fun encode(part: SendMessage): QQNativeOutgoingPart = when (part) {
        is QQNativeFileMessage -> QQNativeOutgoingPart.File(
            MediaResource.uri(part.uri).toFile().toPath(), part.name, part.folderId
        )
        is QQNativeMarketFaceMessage -> QQNativeOutgoingPart.MarketFace(part.id, part.packageId, part.key, part.name)
        is QQNativeGameMessage -> QQNativeOutgoingPart.Game(part.dice, part.result)
        is QQNativeOriginalMessage -> QQNativeOutgoingPart.Original(part.accountId, part.message.deepCopy())
        is QQNativeCardMessage -> QQNativeOutgoingPart.Ark(part.json.toString())
        MessagePartition -> QQNativeOutgoingPart.Partition
        is TextSendMessage -> QQNativeOutgoingPart.Text(part.content)
        is AtSendMessage -> QQNativeOutgoingPart.Mention(part.at)
        is NudgeSendMessage -> QQNativeOutgoingPart.Nudge(part.id)
        is EmojiSendMessage -> QQNativeOutgoingPart.Emoji(part.id, part.type, part.display)
        is VoiceSendMessage -> QQNativeOutgoingPart.Voice(part.voice.toFile().toPath())
        is VideoSendMessage -> QQNativeOutgoingPart.Video(part.video.toFile().toPath())
        is FileSendMessage -> QQNativeOutgoingPart.File(part.resource.toFile().toPath(), part.name)
        is ImageSendMessage -> withContext(Dispatchers.IO) { imagePart(part.image.toFile().toPath()) }
        else -> error("QQNative 不支持扩展消息 ${part.javaClass.name}")
    }

    fun imagePart(image: Path, upload: Boolean = false): QQNativeOutgoingPart.Image {
        return ImageIO.createImageInputStream(image.toFile()).use { stream ->
            val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull() ?: throw IllegalArgumentException("无法读取图片格式")
            try {
                reader.input = stream
                val format = reader.formatName.lowercase()
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (upload) {
                    require(format in setOf("png", "gif", "bmp", "jpeg", "jpg"))
                    require(width > 0 && height > 0 && width.toLong() * height <= 50_000_000)
                }
                QQNativeOutgoingPart.Image(
                    image, ".$format",
                    when (format) {
                        "png" -> 1001
                        "gif" -> 2000
                        "bmp" -> 1005
                        else -> 1000
                    },
                    width, height
                )
            } finally {
                reader.dispose()
            }
        }
    }
}
