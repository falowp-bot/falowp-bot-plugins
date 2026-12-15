package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramMedia
import com.blr19c.falowp.bot.system.api.EmojiSendMessage
import com.blr19c.falowp.bot.system.api.MessageDsl
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import com.blr19c.falowp.bot.system.resource.MediaResource

/**
 * 在系统消息链的当前位置追加平台元素，发送及引用仍由外层 BotApi 处理
 */
fun SendMessage.Builder.telegram(block: TelegramMessageBuilder.() -> Unit) = apply {
    val chatId = adapter("TG")?.receiveMessage?.source?.id?.toLongOrNull()
    block.invoke(TelegramMessageBuilder(chatId, this))
}

/**
 * 匹配原始 Telegram 消息，定时任务等无平台消息的上下文不会触发
 */
fun MessageMatch.Build.telegram(predicate: TelegramMessage.() -> Boolean = { true }) =
    adapter("TG", TelegramMessage::class, predicate)

/**
 * 按声明顺序构建消息。相邻图片和视频组成相册，键盘附加到上一条消息
 */
@MessageDsl
@Suppress("unused")
class TelegramMessageBuilder internal constructor(
    private val chatId: Long?,
    private val builder: SendMessage.Builder = SendMessage.builder()
) {

    internal fun build(): SendMessageChain = builder.build()

    private fun add(message: SendMessage) {
        builder.append(message)
    }

    fun text(text: String) {
        builder.text(text)
    }

    fun link(url: String, label: String = url) = add(TelegramLink(url, label))

    fun html(text: String) = add(textRequest(text, format = TelegramFormat.HTML))
    fun markdown(text: String) = add(textRequest(text, format = TelegramFormat.MARKDOWN_V2))
    fun rich(content: String, markdown: Boolean = false) = add(richRequest(content, markdown))

    fun at(userId: Long) {
        require(userId > 0)
        builder.at(userId.toString())
    }

    fun customEmoji(id: String, fallback: String) = add(EmojiSendMessage(id, "custom_emoji", fallback))

    fun photo(image: MediaResource) {
        builder.image(image)
    }

    fun photo(bytes: ByteArray, caption: String? = null) = photo(TelegramUpload("photo", bytes), caption)
    fun photo(source: String, caption: String? = null) = media(TelegramMediaType.PHOTO, source, caption)
    fun photo(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.PHOTO, upload, caption)
    fun video(source: String, caption: String? = null) = media(TelegramMediaType.VIDEO, source, caption)
    fun video(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.VIDEO, upload, caption)

    fun voice(source: String, caption: String? = null) = media(TelegramMediaType.VOICE, source, caption)
    fun voice(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.VOICE, upload, caption)
    fun audio(source: String, caption: String? = null) = media(TelegramMediaType.AUDIO, source, caption)
    fun audio(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.AUDIO, upload, caption)
    fun document(source: String, caption: String? = null) = media(TelegramMediaType.DOCUMENT, source, caption)
    fun document(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.DOCUMENT, upload, caption)
    fun animation(source: String, caption: String? = null) = media(TelegramMediaType.ANIMATION, source, caption)
    fun animation(upload: TelegramUpload, caption: String? = null) = media(TelegramMediaType.ANIMATION, upload, caption)
    fun videoNote(fileId: String) = media(TelegramMediaType.VIDEO_NOTE, fileId)
    fun videoNote(upload: TelegramUpload) = media(TelegramMediaType.VIDEO_NOTE, upload)

    fun media(type: TelegramMediaType, source: String, caption: String? = null) =
        add(TelegramMediaMessage(type, source, null, caption))

    fun media(type: TelegramMediaType, upload: TelegramUpload, caption: String? = null) =
        add(TelegramMediaMessage(type, null, upload, caption))

    fun album(items: List<TelegramAlbumItem>) = add(albumRequest(items))
    fun livePhoto(photo: String, video: String, caption: String? = null) = add(livePhotoRequest(photo, video, caption))
    fun livePhoto(photo: TelegramUpload, video: TelegramUpload, caption: String? = null) =
        add(livePhotoRequest(photo, video, caption))

    fun audio(resource: MediaResource) = add(TelegramMediaResource(TelegramMediaType.AUDIO, resource))
    fun animation(resource: MediaResource) = add(TelegramMediaResource(TelegramMediaType.ANIMATION, resource))
    fun sticker(resource: MediaResource) = add(TelegramMediaResource(TelegramMediaType.STICKER, resource))

    /**
     * 按原生用途转发收到的附件。其他来源的资源作为普通文档发送
     */
    fun attachment(file: ReceiveMessage.File) {
        when (file.resource.source(TelegramMedia.Source::class.java)?.type) {
            TelegramMediaType.AUDIO -> audio(file.resource)
            TelegramMediaType.ANIMATION -> animation(file.resource)
            TelegramMediaType.STICKER -> sticker(file.resource)
            else -> builder.file(file)
        }
    }

    fun sticker(source: String) = add(stickerRequest(source))
    fun sticker(upload: TelegramUpload) = add(stickerRequest(upload))
    fun location(latitude: Double, longitude: Double) = add(locationRequest(latitude, longitude))
    fun venue(latitude: Double, longitude: Double, title: String, address: String) =
        add(venueRequest(latitude, longitude, title, address))

    /**
     * 保留原场所的名称和地址，普通坐标仍发送为位置
     */
    fun location(place: TelegramLocation) {
        if (place.title != null && place.address != null) {
            venue(place.latitude, place.longitude, place.title, place.address)
        } else {
            location(place.latitude, place.longitude)
        }
    }

    fun contact(person: TelegramContact) = contact(person.phone, person.name)
    fun contact(phone: String, firstName: String) = add(contactRequest(phone, firstName))
    fun dice(dice: TelegramDice = TelegramDice.DICE) = add(diceRequest(dice))
    fun poll(question: String, options: List<String>, anonymous: Boolean = true, multiple: Boolean = false) =
        add(pollRequest(question, options, anonymous, multiple))

    fun copy(messageId: Long, fromChatId: Long = sourceChat()) = add(relayRequest("copyMessage", fromChatId, messageId))
    fun forward(messageId: Long, fromChatId: Long = sourceChat()) =
        add(relayRequest("forwardMessage", fromChatId, messageId))

    private fun sourceChat(): Long = requireNotNull(chatId) { "独立构建消息时需要指定来源会话" }

    fun keyboard(keyboard: TelegramKeyboard) = add(keyboard)
    fun buttons(block: TelegramButtons.() -> Unit) = keyboard(TelegramKeyboard.Inline(TelegramButtons().apply(block).rows))
}

@MessageDsl
@Suppress("unused")
class TelegramButtons internal constructor() {
    internal val rows = mutableListOf<List<TelegramButton>>()

    fun row(block: TelegramButtonRow.() -> Unit) {
        rows += TelegramButtonRow().apply(block).buttons
    }
}

@MessageDsl
@Suppress("unused")
class TelegramButtonRow internal constructor() {
    internal val buttons = mutableListOf<TelegramButton>()

    fun callback(text: String, data: String) {
        buttons += TelegramButton(text, data)
    }

    fun url(text: String, url: String) {
        buttons += TelegramButton(text, url = url)
    }
}
