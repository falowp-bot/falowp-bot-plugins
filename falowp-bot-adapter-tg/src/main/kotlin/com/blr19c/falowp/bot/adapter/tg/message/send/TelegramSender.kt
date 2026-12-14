package com.blr19c.falowp.bot.adapter.tg.message.send

import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.database.TelegramStore
import com.blr19c.falowp.bot.system.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

/**
 * 按链生成发送计划。先检查全部消息及本地附件，再依次请求平台
 */
internal class TelegramSender(
    private val client: TelegramClient,
    private val store: TelegramStore,
    private val target: TelegramTarget
) {
    private val plan = mutableListOf<TelegramRequest>()
    private val album = mutableListOf<TelegramAlbumItem>()
    private var albumEntities = emptyList<Map<String, Any>>()
    private val text = StringBuilder()
    private val entities = mutableListOf<Map<String, Any>>()
    private var uploadBytes = 0
    private var characters = 0

    suspend fun prepare(chains: List<SendMessageChain>) {
        for (chain in chains) {
            val first = plan.size
            for (part in chain.messageList) {
                when (part) {
                    is AtSendMessage -> mention(part.at)
                    is TextSendMessage -> append(part.content)
                    is EmojiSendMessage -> emoji(part)
                    is ImageSendMessage -> media(attachment(TelegramMediaType.PHOTO, part.image.info))
                    is VideoSendMessage -> media(attachment(TelegramMediaType.VIDEO, part.video.toString()))
                    is VoiceSendMessage -> media(attachment(TelegramMediaType.VOICE, part.voice.toString()))
                    is NudgeSendMessage -> throw UnsupportedOperationException("Telegram 不支持戳一戳")
                    is TelegramKeyboard -> {
                        if (part !is TelegramKeyboard.Inline && target.chatId < 0) {
                            require(store.type(target.chatId) != "channel") { "频道仅支持行内按钮" }
                        }
                        flush()
                        require(plan.size > first) { "键盘前必须有消息" }
                        plan[plan.lastIndex] = plan.last().keyboard(part)
                    }
                    is TelegramMediaMessage -> media(part)
                    is TelegramRequest -> {
                        flush()
                        plan += part
                    }
                    else -> throw UnsupportedOperationException("Telegram 不支持消息类型 ${part.javaClass.simpleName}")
                }
            }
            flush()
            require(plan.size > first) { "没有可发送的 Telegram 消息" }
        }
        require(plan.isNotEmpty()) { "消息链不能为空" }
    }

    /**
     * 跨消息保留话题，仅首条消息引用原消息。网络失败不重发已成功的部分
     */
    suspend fun execute(): List<Long> {
        val ids = mutableListOf<Long>()
        for ([index, request] in plan.withIndex()) {
            val destination = if (index == 0) target else target.copy(replyTo = null)
            val result = request.execute(client, destination)
            if (result.isArray) result.forEach { ids += it.path("message_id").asLong() }
            else ids += result.path("message_id").asLong()
        }
        return ids
    }

    /**
     * 文本分段不拆开代理对，实体的偏移量使用 UTF-16
     */
    private fun append(value: String) {
        flushAlbum()
        var start = 0
        var remaining = value.codePointCount(0, value.length)
        while (remaining > 0) {
            if (characters == TEXT_LIMIT) flushText()
            val count = minOf(TEXT_LIMIT - characters, remaining)
            val end = if (count == remaining) value.length else value.offsetByCodePoints(start, count)
            text.append(value, start, end)
            characters += count
            remaining -= count
            start = end
        }
    }

    private fun emoji(part: EmojiSendMessage) {
        val label = part.display.ifBlank { part.id }
        require(label.isNotBlank()) { "表情内容不能为空" }
        if (part.type == "custom_emoji") {
            require(part.id.isNotBlank() && part.display.isNotBlank()) { "自定义表情需要 ID 和回退表情" }
            entity(label, mapOf("type" to "custom_emoji", "custom_emoji_id" to part.id))
        } else append(label)
    }

    private suspend fun mention(value: String) {
        require(value.isNotBlank()) { "提及对象不能为空" }
        val id = value.toLongOrNull()?.takeIf { it > 0 } ?: return append("@${value.removePrefix("@")} ")
        val label = "@${store.name(target.chatId, id) ?: id}"
        entity(label, mapOf("type" to "text_link", "url" to "tg://user?id=$id"))
        append(" ")
    }

    private fun entity(label: String, fields: Map<String, Any>) {
        flushAlbum()
        val count = label.codePointCount(0, label.length)
        require(count <= TEXT_LIMIT) { "文本实体过长" }
        if (characters + count > TEXT_LIMIT || entities.size >= 100) flushText()
        entities += fields + mapOf("offset" to text.length, "length" to label.length)
        text.append(label)
        characters += count
    }

    private fun flush() {
        flushAlbum()
        flushText()
    }

    private fun flushText() {
        if (text.isNotBlank()) plan += textRequest(text.toString(), entities.toList())
        clearText()
    }

    private fun clearText() {
        characters = 0
        text.clear()
        entities.clear()
    }

    /**
     * 紧邻媒体的短文本作为说明，保留提及和自定义表情。已有说明时不覆盖
     */
    private fun media(message: TelegramMediaMessage) {
        val type = message.type
        val groupable = type == TelegramMediaType.PHOTO || type == TelegramMediaType.VIDEO
        if (!groupable) flushAlbum()
        if (characters > CAPTION_LIMIT || message.caption != null || type == TelegramMediaType.VIDEO_NOTE) flushText()
        val item = if (text.isBlank()) message else TelegramMediaMessage(
            type, message.source, message.upload, text.toString()
        )
        if (groupable) {
            val size = album.sumOf { it.message.upload?.bytes?.size ?: 0 } + (item.upload?.bytes?.size ?: 0)
            if (size > UPLOAD_LIMIT || album.size == 10) flushAlbum()
            if (album.isEmpty()) albumEntities = entities.toList()
            album += TelegramAlbumItem(item)
        } else {
            plan += item.request(entities.toList())
        }
        clearText()
    }

    private fun flushAlbum() {
        if (album.isEmpty()) return
        plan += album.singleOrNull()?.message?.request(albumEntities) ?: albumRequest(album, albumEntities)
        album.clear()
        albumEntities = emptyList()
    }

    /**
     * 限制单次预读总量，避免一条消息链将大量本地文件同时加载到堆中
     */
    private suspend fun attachment(type: TelegramMediaType, source: String): TelegramMediaMessage {
        if (source.startsWith("https:", true) || source.startsWith("http:", true)) {
            return TelegramMediaMessage(type, source, null, null)
        }
        val limit = minOf(if (type == TelegramMediaType.PHOTO) PHOTO_LIMIT else UPLOAD_LIMIT, MAX_BUFFER - uploadBytes)
        val upload = withContext(Dispatchers.IO) {
            if (source.startsWith("file:")) {
                val path = Path.of(URI(source))
                require(Files.isRegularFile(path) && Files.size(path) in 1L..limit) { "媒体文件无效或超过上传限制" }
                val bytes = Files.newInputStream(path).use { it.readNBytes(limit + 1) }
                require(bytes.size <= limit) { "文件或消息链超过预读限制" }
                TelegramUpload(path.fileName.toString(), bytes)
            } else {
                require(type == TelegramMediaType.PHOTO) { "语音和视频仅支持网络地址或文件 URI" }
                val data = source.substringAfter("base64,")
                require(data.length <= (limit + 2) / 3 * 4) { "图片或消息链超过预读限制" }
                val bytes = Base64.getDecoder().decode(data)
                require(bytes.size <= limit) { "图片或消息链超过预读限制" }
                TelegramUpload("photo", bytes)
            }
        }
        uploadBytes += upload.bytes.size
        return TelegramMediaMessage(type, null, upload, null)
    }

    private companion object {
        const val MAX_BUFFER = 100 * 1024 * 1024
    }
}
