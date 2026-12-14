@file:Suppress("unused")

package com.blr19c.falowp.bot.adapter.tg.api

/**
 * 相册中的媒体，使用已有文件或直接上传
 */
class TelegramAlbumItem internal constructor(internal val message: TelegramMediaMessage) {
    constructor(type: TelegramMediaType, source: String, caption: String? = null) :
            this(TelegramMediaMessage(type, source, null, caption))

    constructor(type: TelegramMediaType, upload: TelegramUpload, caption: String? = null) :
            this(TelegramMediaMessage(type, null, upload, caption))

    init {
        require(message.type in albumTypes) { "该媒体类型不支持相册" }
    }

    private companion object {
        val albumTypes = setOf(
            TelegramMediaType.PHOTO, TelegramMediaType.VIDEO, TelegramMediaType.AUDIO, TelegramMediaType.DOCUMENT
        )
    }
}

/**
 * 发送相册，照片与视频允许混排，音频和文件分别独立成组
 */
suspend fun TelegramClient.sendMediaGroup(target: TelegramTarget, items: List<TelegramAlbumItem>): List<TelegramMessage> {
    return albumRequest(items).execute(this, target).values().map(::TelegramMessage)
}

internal fun albumRequest(
    items: List<TelegramAlbumItem>, entities: List<Map<String, Any>> = emptyList()
): TelegramRequest {
    require(items.size in 2..10) { "相册必须包含 2 到 10 个媒体" }
    val types = items.map { it.message.type }.distinct()
    require(types.size == 1 || types.all { it == TelegramMediaType.PHOTO || it == TelegramMediaType.VIDEO }) {
        "相册中的音频和文件不能与其他类型混排"
    }
    val files = mutableMapOf<String, TelegramUpload>()
    val media = items.mapIndexed { index, entry ->
        val item = entry.message
        val key = "media$index"
        val source = item.upload?.let {
            files[key] = it
            "attach://$key"
        } ?: item.source
        mapOf(
            "type" to item.type.field, "media" to source, "caption" to item.caption,
            "caption_entities" to entities.takeIf { index == 0 && it.isNotEmpty() }
        )
    }
    return TelegramRequest("sendMediaGroup", mapOf("media" to media), files)
}
