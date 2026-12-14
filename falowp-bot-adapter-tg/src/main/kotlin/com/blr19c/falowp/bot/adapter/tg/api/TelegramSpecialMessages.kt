@file:Suppress("unused")

package com.blr19c.falowp.bot.adapter.tg.api

/**
 * 发送动画骰子
 */
suspend fun TelegramClient.sendDice(target: TelegramTarget, dice: TelegramDice = TelegramDice.DICE): TelegramMessage {
    return diceRequest(dice).single(this, target)
}

/**
 * 发送带名称和地址的地点卡片
 */
suspend fun TelegramClient.sendVenue(
    target: TelegramTarget, latitude: Double, longitude: Double, title: String, address: String
): TelegramMessage = venueRequest(latitude, longitude, title, address).single(this, target)

/**
 * 发送富消息，使用 Telegram 富消息的 HTML 或 Markdown 语法
 */
suspend fun TelegramClient.sendRichMessage(
    target: TelegramTarget, content: String, markdown: Boolean = false
): TelegramMessage = richRequest(content, markdown).single(this, target)

/**
 * 用已有的照片和视频文件 ID 发送实况照片
 */
suspend fun TelegramClient.sendLivePhoto(
    target: TelegramTarget, photo: String, video: String, caption: String? = null
): TelegramMessage = livePhotoRequest(photo, video, caption).single(this, target)

/**
 * 上传实况照片的静态图片和视频
 */
suspend fun TelegramClient.sendLivePhoto(
    target: TelegramTarget, photo: TelegramUpload, video: TelegramUpload, caption: String? = null
): TelegramMessage = livePhotoRequest(photo, video, caption).single(this, target)

internal fun locationRequest(latitude: Double, longitude: Double): TelegramRequest {
    require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "经纬度超出范围" }
    return TelegramRequest("sendLocation", mapOf("latitude" to latitude, "longitude" to longitude))
}

internal fun venueRequest(latitude: Double, longitude: Double, title: String, address: String): TelegramRequest {
    require(title.isNotBlank() && address.isNotBlank()) { "地点名称和地址不能为空" }
    val coordinates = locationRequest(latitude, longitude).fields
    return TelegramRequest("sendVenue", coordinates + mapOf("title" to title, "address" to address))
}

internal fun contactRequest(phone: String, firstName: String): TelegramRequest {
    require(phone.isNotBlank() && firstName.isNotBlank()) { "联系人姓名和电话号码不能为空" }
    return TelegramRequest("sendContact", mapOf("phone_number" to phone, "first_name" to firstName))
}

internal fun stickerRequest(source: String): TelegramRequest {
    checkSource(source)
    return TelegramRequest("sendSticker", mapOf("sticker" to source))
}

internal fun stickerRequest(upload: TelegramUpload) = TelegramRequest(
    "sendSticker", emptyMap(), mapOf("sticker" to upload)
)

internal fun diceRequest(dice: TelegramDice) = TelegramRequest("sendDice", mapOf("emoji" to dice.emoji))

internal fun richRequest(content: String, markdown: Boolean): TelegramRequest {
    require(content.isNotBlank()) { "富消息不能为空" }
    val key = if (markdown) "markdown" else "html"
    return TelegramRequest("sendRichMessage", mapOf("rich_message" to mapOf(key to content)))
}

internal fun livePhotoRequest(photo: String, video: String, caption: String?): TelegramRequest {
    checkSource(photo, false)
    checkSource(video, false)
    caption?.checkLength(CAPTION_LIMIT, "媒体说明")
    return TelegramRequest("sendLivePhoto", mapOf("photo" to photo, "live_photo" to video, "caption" to caption))
}

internal fun livePhotoRequest(photo: TelegramUpload, video: TelegramUpload, caption: String?): TelegramRequest {
    require(photo.bytes.size <= PHOTO_LIMIT && video.bytes.size <= PHOTO_LIMIT) { "实况照片的图片和视频各不能超过 10 MiB" }
    caption?.checkLength(CAPTION_LIMIT, "媒体说明")
    return TelegramRequest("sendLivePhoto", mapOf("caption" to caption), mapOf("photo" to photo, "live_photo" to video))
}
