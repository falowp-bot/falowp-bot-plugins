@file:Suppress("unused")

package com.blr19c.falowp.bot.adapter.tg.api

import com.fasterxml.jackson.annotation.JsonValue

/**
 * 消息目标，话题和引用均限定在当前会话内
 */
data class TelegramTarget(
    val chatId: Long,
    val threadId: Long? = null,
    val replyTo: Long? = null,
    val directTopicId: Long? = null,
    val businessConnectionId: String? = null
) {
    init {
        require(chatId != 0L) { "Telegram 会话 ID 不能为零" }
        require(threadId == null || threadId > 0) { "话题 ID 必须为正整数" }
        require(replyTo == null || replyTo > 0) { "引用消息 ID 必须为正整数" }
        require(directTopicId == null || directTopicId > 0) { "频道私信话题 ID 必须为正整数" }
    }

    internal fun parameters() = mapOf(
        "chat_id" to chatId,
        "message_thread_id" to threadId,
        "direct_messages_topic_id" to directTopicId,
        "business_connection_id" to businessConnectionId,
        "reply_parameters" to replyTo?.let { mapOf("message_id" to it, "allow_sending_without_reply" to true) }
    )
}

/**
 * Telegram 媒体类型及上传字段
 */
enum class TelegramMediaType(internal val method: String, @get:JsonValue internal val field: String) {
    PHOTO("sendPhoto", "photo"),
    VIDEO("sendVideo", "video"),
    VOICE("sendVoice", "voice"),
    AUDIO("sendAudio", "audio"),
    DOCUMENT("sendDocument", "document"),
    ANIMATION("sendAnimation", "animation"),
    STICKER("sendSticker", "sticker"),
    VIDEO_NOTE("sendVideoNote", "video_note");

    internal val supportsCaption: Boolean
        get() = this != VIDEO_NOTE && this != STICKER
}

/**
 * 发送纯文本或带实体标记的消息
 */
suspend fun TelegramClient.sendMessage(
    target: TelegramTarget,
    text: String,
    entities: List<Map<String, Any>> = emptyList(),
    buttons: List<List<TelegramButton>> = emptyList(),
    format: TelegramFormat? = null,
    keyboard: TelegramKeyboard? = null
): TelegramMessage {
    require(buttons.isEmpty() || keyboard == null) { "只能指定一种键盘" }
    val markup = keyboard ?: buttons.takeIf { it.isNotEmpty() }?.let { TelegramKeyboard.Inline(it) }
    val request = textRequest(text, entities, format)
    return (markup?.let(request::keyboard) ?: request).single(this, target)
}

/**
 * 上传并发送媒体
 */
suspend fun TelegramClient.sendMedia(
    target: TelegramTarget,
    type: TelegramMediaType,
    upload: TelegramUpload,
    caption: String? = null,
    format: TelegramFormat? = null,
    keyboard: TelegramKeyboard? = null
): TelegramMessage {
    val request = TelegramMediaMessage(type, null, upload, caption).request(format = format)
    return (keyboard?.let(request::keyboard) ?: request).single(this, target)
}

/**
 * 通过已有的 file_id 或外部地址发送媒体
 * 视频便笺仅支持文件 ID 或上传。通过链接发送文档仅支持 PDF 和 ZIP，语音链接应指向 1 MB 内的 OGG 文件
 */
suspend fun TelegramClient.sendMedia(
    target: TelegramTarget,
    type: TelegramMediaType,
    source: String,
    caption: String? = null,
    format: TelegramFormat? = null,
    keyboard: TelegramKeyboard? = null
): TelegramMessage {
    val request = TelegramMediaMessage(type, source, null, caption).request(format = format)
    return (keyboard?.let(request::keyboard) ?: request).single(this, target)
}

/**
 * 编辑会话中的文本消息
 */
suspend fun TelegramClient.editMessageText(chatId: Long, messageId: Long, text: String): TelegramMessage {
    require(text.isNotBlank()) { "Telegram 文本不能为空" }
    text.checkLength(TEXT_LIMIT, "文本")
    val parameters = mapOf("chat_id" to chatId, "message_id" to messageId, "text" to text)
    return TelegramMessage(call("editMessageText", parameters))
}

/**
 * 删除指定消息
 */
suspend fun TelegramClient.deleteMessage(chatId: Long, messageId: Long): Boolean {
    return call("deleteMessage", mapOf("chat_id" to chatId, "message_id" to messageId)).asBoolean()
}

/**
 * 转发已有消息
 */
suspend fun TelegramClient.forwardMessage(chatId: Long, fromChatId: Long, messageId: Long): TelegramMessage {
    return forwardMessage(TelegramTarget(chatId), fromChatId, messageId)
}

/**
 * 向指定话题转发已有消息，平台转发不使用引用参数
 */
suspend fun TelegramClient.forwardMessage(target: TelegramTarget, fromChatId: Long, messageId: Long): TelegramMessage {
    return relayRequest("forwardMessage", fromChatId, messageId).single(this, target)
}

/**
 * 复制已有消息，保留目标话题和引用，不附带转发来源
 */
suspend fun TelegramClient.copyMessage(target: TelegramTarget, fromChatId: Long, messageId: Long): Long {
    val result = relayRequest("copyMessage", fromChatId, messageId).execute(this, target)
    return result.path("message_id").asLong()
}

internal fun relayRequest(method: String, fromChatId: Long, messageId: Long): TelegramRequest {
    require(fromChatId != 0L && messageId > 0) { "来源会话或消息 ID 无效" }
    return TelegramRequest(method, mapOf("from_chat_id" to fromChatId, "message_id" to messageId))
}

/**
 * 编辑图片、视频等媒体的说明文字
 */
suspend fun TelegramClient.editMessageCaption(chatId: Long, messageId: Long, caption: String): TelegramMessage {
    caption.checkLength(CAPTION_LIMIT, "媒体说明")
    val parameters = mapOf("chat_id" to chatId, "message_id" to messageId, "caption" to caption)
    return TelegramMessage(call("editMessageCaption", parameters))
}

/**
 * 发送地理位置
 */
suspend fun TelegramClient.sendLocation(target: TelegramTarget, latitude: Double, longitude: Double): TelegramMessage {
    return locationRequest(latitude, longitude).single(this, target)
}

/**
 * 发送联系人名片
 */
suspend fun TelegramClient.sendContact(target: TelegramTarget, phone: String, firstName: String): TelegramMessage {
    return contactRequest(phone, firstName).single(this, target)
}

/**
 * 发送已有贴纸或网络 WebP 贴纸
 */
suspend fun TelegramClient.sendSticker(target: TelegramTarget, fileId: String): TelegramMessage {
    return stickerRequest(fileId).single(this, target)
}

/**
 * 上传并发送贴纸
 */
suspend fun TelegramClient.sendSticker(target: TelegramTarget, sticker: TelegramUpload): TelegramMessage {
    return stickerRequest(sticker).single(this, target)
}
