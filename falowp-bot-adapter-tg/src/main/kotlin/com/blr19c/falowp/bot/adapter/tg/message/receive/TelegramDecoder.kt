package com.blr19c.falowp.bot.adapter.tg.message.receive

import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.database.TelegramStore
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramMedia
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.expand.ImageUrl
import com.blr19c.falowp.bot.system.systemConfigListProperty
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

/**
 * 将 Telegram 消息转换为系统消息，引用消息按需解析一层
 */
internal class TelegramDecoder(
    private val client: TelegramClient,
    private val store: TelegramStore,
    private val media: TelegramMedia,
    private val me: TelegramUser
) {
    suspend fun self() = BotSelf.Default(me.id.toString(), me.displayName, media.avatar(me.id))
    private val ordinary = ConcurrentHashMap<Pair<Long, Long>, Long>()

    suspend fun decode(message: TelegramMessage, quoted: Boolean = false): ReceiveMessage? {
        val raw = message.raw
        val mentions = mutableListOf<ReceiveMessage.User>()
        val text = text(message, mentions, quoted) ?: return null
        val reply = raw.get("reply_to_message")?.takeUnless { quoted }
        if (reply?.path("from")?.path("id")?.asLong() == me.id) mentions += me.user()
        val photo = raw.path("photo").maxByOrNull { it.path("width").asLong() * it.path("height").asLong() }
        val image = photo?.let { media.file(it) }?.let { ImageUrl(it.toString()) }
        val voice = raw.get("voice")?.let { node ->
            media.file(node)?.let { ReceiveMessage.Voice(node.path("file_id").asString(), it) }
        }
        val content = ReceiveMessage.Content.empty().copy(
            message = text,
            at = mentions.distinctBy { it.id },
            image = listOfNotNull(image),
            voice = voice,
            video = (raw.get("video") ?: raw.get("video_note"))?.let { video(it) },
            file = listOfNotNull(attachment(raw)),
            reference = { reply?.let { decode(TelegramMessage(it), true) } }
        )
        return ReceiveMessage(
            message.id.toString(), content.toMessageType(), content, sender(message, quoted),
            message.chat.source(), self(), ReceiveMessage.Adapter("TG", message)
        )
    }

    /**
     * 只移除能对应到用户的实体，避免把普通文本、邮箱或同名片段当作提及
     */
    private suspend fun text(
        message: TelegramMessage,
        mentions: MutableList<ReceiveMessage.User>,
        quoted: Boolean
    ): String? {
        val text = message.text
        val key = if (message.raw.has("text")) "entities" else "caption_entities"
        val result = StringBuilder()
        var cursor = 0
        for (entity in message.raw.path(key).sortedBy { it.path("offset").asInt() }) {
            val start = entity.path("offset").asInt(-1)
            val length = entity.path("length").asInt()
            if (start < cursor || length <= 0 || length > text.length - start) continue
            val end = start + length
            val value = text.substring(start, end)
            val user = when (entity.path("type").asString()) {
                "bot_command" -> {
                    if ('@' !in value) continue
                    if (!value.substringAfter('@').equals(me.username, true)) {
                        if (!quoted && start == 0) return null
                        continue
                    }
                    result.append(text, cursor, start).append(value.substringBefore('@'))
                    cursor = end
                    mentions += me.user()
                    continue
                }
                "text_mention" -> entity.get("user")?.decode<TelegramUser>()?.user() ?: continue
                "mention" -> {
                    val name = value.removePrefix("@")
                    if (name.equals(me.username, true)) me.user()
                    else {
                        val id = store.member(message.chat.id, name) ?: continue
                        ReceiveMessage.User.empty().copy(id = id.toString(), nickname = name)
                    }
                }
                else -> continue
            }
            result.append(text, cursor, start)
            cursor = end
            mentions += user
        }
        return result.append(text, cursor, text.length).toString().trim()
    }

    /**
     * 频道代发、匿名管理员和引用的发送者均不继承操作者权限
     */
    private suspend fun sender(message: TelegramMessage, quoted: Boolean): ReceiveMessage.User {
        val chat = message.raw.get("sender_chat")?.decode<TelegramChat>()
        val sender = message.sender
        if (chat != null || sender == null) {
            val source = chat ?: message.chat
            return ReceiveMessage.User.empty().copy(id = source.id.toString(), nickname = source.title.orEmpty())
        }
        if (quoted || sender.bot) return sender.user()
        return actor(sender, message.chat)
    }

    suspend fun actor(sender: TelegramUser, chat: TelegramChat?): ReceiveMessage.User {
        val auth = when {
            sender.id.toString() in systemConfigListProperty("administrator") { emptyList() } -> ApiAuth.ADMINISTRATOR
            chat != null && (chat.type == "group" || chat.type == "supergroup") -> role(chat.id, sender.id)
            else -> ApiAuth.ORDINARY_MEMBER
        }
        return sender.user().copy(auth = auth, avatar = media.avatar(sender.id))
    }

    /**
     * 仅短期缓存普通成员，管理权限每次确认，查询失败时不授予权限
     */
    private suspend fun role(chatId: Long, userId: Long): ApiAuth {
        val key = chatId to userId
        val now = System.currentTimeMillis()
        if ((ordinary[key] ?: 0) > now) return ApiAuth.ORDINARY_MEMBER
        val status = try {
            client.getChatMember(chatId, userId).path("status").asString()
        } catch (_: TelegramException) {
            return ApiAuth.ORDINARY_MEMBER
        }
        if (status == "creator" || status == "administrator") return ApiAuth.MANAGER
        if (ordinary.size >= 4096) ordinary.clear()
        ordinary[key] = now + 60_000
        return ApiAuth.ORDINARY_MEMBER
    }

    /**
     * 成员身份变化后重新查询平台权限
     */
    fun invalidateRole(chatId: Long, userId: Long) {
        ordinary.remove(chatId to userId)
    }

    private suspend fun video(node: JsonNode): ReceiveMessage.Video? {
        val uri = media.file(node) ?: return null
        val thumbnail = node.get("thumbnail")?.let { media.file(it) }?.let { ImageUrl(it.toString()) }
        return ReceiveMessage.Video(
            node.path("file_id").asString(), thumbnail ?: ImageUrl.empty(), uri, node.path("file_size").asLong(0)
        )
    }

    private suspend fun attachment(raw: JsonNode): ReceiveMessage.File? {
        val type = listOf("animation", "document", "audio", "sticker").firstOrNull { raw.has(it) } ?: return null
        val node = raw.path(type)
        val uri = media.file(node) ?: return null
        return ReceiveMessage.File(
            node.path("file_id").asString(), node.path("mime_type").asString(type),
            node.path("file_name").asString(uri.path.substringAfterLast('/')), uri, node.path("file_size").asLong(0)
        )
    }
}

internal fun TelegramUser.user() = ReceiveMessage.User.empty().copy(id = id.toString(), nickname = displayName)

internal fun TelegramChat.source(): ReceiveMessage.Source {
    val sourceType = when (type) {
        "private" -> SourceTypeEnum.PRIVATE
        "group", "supergroup", "channel" -> SourceTypeEnum.GROUP
        else -> SourceTypeEnum.UNKNOWN
    }
    return ReceiveMessage.Source(id.toString(), sourceType)
}
