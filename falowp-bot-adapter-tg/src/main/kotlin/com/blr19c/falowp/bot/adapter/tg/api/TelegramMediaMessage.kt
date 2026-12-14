package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.api.SendMessage

/**
 * Telegram 媒体消息，发送钩子可以在组装相册前读取媒体类型、来源和说明
 */
class TelegramMediaMessage internal constructor(
    val type: TelegramMediaType,
    val source: String?,
    val upload: TelegramUpload?,
    val caption: String?
) : SendMessage {
    init {
        require((source == null) != (upload == null)) { "必须指定一种媒体来源" }
        if (source != null) checkSource(source, allowUrl = type != TelegramMediaType.VIDEO_NOTE)
        if (type == TelegramMediaType.PHOTO) require((upload?.bytes?.size ?: 0) <= PHOTO_LIMIT) { "图片超过 10 MiB" }
        if (type == TelegramMediaType.VIDEO_NOTE) require(caption == null) { "视频便笺不支持说明" }
        caption?.checkLength(CAPTION_LIMIT, "媒体说明")
    }

    internal fun request(
        entities: List<Map<String, Any>> = emptyList(), format: TelegramFormat? = null
    ): TelegramRequest {
        require(format == null || type != TelegramMediaType.VIDEO_NOTE) { "视频便笺不支持格式化" }
        val fields = mapOf(
            "caption" to caption, "caption_entities" to entities.ifEmpty { null }, "parse_mode" to format?.value
        )
        return if (upload == null) TelegramRequest(type.method, fields + (type.field to source))
        else TelegramRequest(type.method, fields, mapOf(type.field to upload))
    }
}
