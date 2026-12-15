package com.blr19c.falowp.bot.adapter.tg.capability

import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.fasterxml.jackson.annotation.JsonValue

/**
 * Telegram 消息管理，复制和转发的来源、目标均为当前会话
 */
internal class TelegramMessageCapabilities(session: TelegramSession) : TelegramCapabilityGroup(session) {
    @Capability(id = "tg.chat.info", name = "会话信息", desc = "查询当前会话的标识、类型、标题和用户名", readOnly = true)
    suspend fun CapabilityContext.chatInfo(): TelegramChat = telegram { getChat(it.chatId) }

    @Capability(id = "tg.message.editText", name = "编辑消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.editText(
        @CapabilityParam("消息 ID") messageId: Long,
        @CapabilityParam("新的消息内容") text: String
    ): Long = telegram { editMessageText(it.chatId, messageId.positiveId(), text).id }

    @Capability(id = "tg.message.editCaption", name = "编辑媒体说明", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.editCaption(
        @CapabilityParam("消息 ID") messageId: Long,
        @CapabilityParam("新的媒体说明，空字符串清除说明") caption: String
    ): Long = telegram { editMessageCaption(it.chatId, messageId.positiveId(), caption).id }

    @Capability(id = "tg.message.delete", name = "删除消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.delete(@CapabilityParam("消息 ID") messageId: Long): Boolean =
        telegram { deleteMessage(it.chatId, messageId.positiveId()) }

    @Capability(id = "tg.message.pin", name = "置顶消息", desc = "静默置顶当前会话中的消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.pin(@CapabilityParam("消息 ID") messageId: Long): Boolean =
        telegram { pinChatMessage(it.chatId, messageId.positiveId()) }

    @Capability(id = "tg.message.unpin", name = "取消置顶", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.unpin(@CapabilityParam("消息 ID") messageId: Long): Boolean =
        telegram { unpinChatMessage(it.chatId, messageId.positiveId()) }

    @Capability(id = "tg.message.react", name = "表情回应", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.react(
        @CapabilityParam("消息 ID") messageId: Long,
        @CapabilityParam("单个表情，空字符串表示清除") emoji: String
    ): Boolean = telegram { setMessageReaction(it.chatId, messageId.positiveId(), emoji.ifBlank { null }) }

    @Capability(id = "tg.message.copy", name = "复制消息", desc = "在当前会话内复制消息，不附带转发来源", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.copyMessage(@CapabilityParam("消息 ID") messageId: Long): Long =
        sendTelegram { copy(messageId) }.first()

    @Capability(id = "tg.message.forward", name = "转发消息", desc = "在当前会话内转发已有消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.forward(@CapabilityParam("消息 ID") messageId: Long): Long =
        sendTelegram { forward(messageId) }.first()

    @Capability(id = "tg.message.sendMedia", name = "发送媒体", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendMedia(
        @CapabilityParam("媒体类型") type: TelegramMediaType,
        @CapabilityParam(SOURCE) source: String,
        @CapabilityParam("媒体说明") caption: String? = null
    ): Long = sendTelegram { media(type, mediaSource(source), caption) }.first()

    @Capability(
        id = "tg.message.sendAlbum", name = "发送相册", desc = "图片与视频可以混排，音频和文档分别成组",
        auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun CapabilityContext.sendAlbum(@CapabilityParam("按顺序提供 2 到 10 项媒体") items: List<AlbumItem>): List<Long> =
        sendTelegram {
            require(items.size in 2..10) { "相册必须包含 2 到 10 个媒体" }
            album(items.map { (val type, val source, val caption) ->
                TelegramAlbumItem(type.media, mediaSource(source), caption)
            })
        }

    @Capability(id = "tg.message.sendSticker", name = "发送贴纸", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendSticker(@CapabilityParam("贴纸文件 ID 或静态 WebP 的 HTTPS 地址") fileId: String): Long =
        sendTelegram { sticker(mediaSource(fileId)) }.first()

    @Capability(id = "tg.message.sendLivePhoto", name = "发送实况照片", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendLivePhoto(
        @CapabilityParam("静态图片文件 ID") photo: String,
        @CapabilityParam("实况视频文件 ID") video: String,
        @CapabilityParam("照片说明") caption: String? = null
    ): Long = sendTelegram { livePhoto(photo, video, caption) }.first()

    @Capability(id = "tg.message.sendDice", name = "发送动画骰子", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendDice(
        @CapabilityParam("互动表情") emoji: TelegramDice = TelegramDice.DICE
    ): Long = sendTelegram { dice(emoji) }.first()

    @Capability(id = "tg.message.sendVenue", name = "发送地点卡片", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendVenue(
        @CapabilityParam("纬度") latitude: Double,
        @CapabilityParam("经度") longitude: Double,
        @CapabilityParam("地点名称") title: String,
        @CapabilityParam("地址") address: String
    ): Long = sendTelegram { venue(latitude, longitude, title, address) }.first()

    @Capability(id = "tg.message.sendLocation", name = "发送位置", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendLocation(
        @CapabilityParam("纬度") latitude: Double,
        @CapabilityParam("经度") longitude: Double
    ): Long = sendTelegram { location(latitude, longitude) }.first()

    @Capability(id = "tg.message.sendContact", name = "发送名片", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendContact(
        @CapabilityParam("电话号码") phone: String,
        @CapabilityParam("姓名") firstName: String
    ): Long = sendTelegram { contact(phone, firstName) }.first()

    /**
     * 只允许平台文件或由 Telegram 获取的网络资源，拒绝服务器路径和附件引用
     */
    private fun mediaSource(source: String): String {
        checkSource(source, allowUrl = source.startsWith("https://"))
        return source
    }

    data class AlbumItem(
        @param:CapabilityParam("媒体类型") val type: AlbumType,
        @param:CapabilityParam(SOURCE) val source: String,
        @param:CapabilityParam("媒体说明") val caption: String? = null
    )

    /**
     * 由能力参数反序列化选择相册允许的媒体类型
     */
    @Suppress("unused")
    enum class AlbumType(val media: TelegramMediaType) {
        PHOTO(TelegramMediaType.PHOTO), VIDEO(TelegramMediaType.VIDEO),
        AUDIO(TelegramMediaType.AUDIO), DOCUMENT(TelegramMediaType.DOCUMENT);

        @get:JsonValue
        val key: String get() = media.field
    }

    private companion object {
        const val SOURCE = "Telegram 文件 ID 或 HTTPS 地址"
    }
}
