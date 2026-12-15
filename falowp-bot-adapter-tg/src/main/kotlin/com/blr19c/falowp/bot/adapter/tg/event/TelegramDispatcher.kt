package com.blr19c.falowp.bot.adapter.tg.event

import com.blr19c.falowp.bot.adapter.tg.TGApplication
import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.database.TelegramStore
import com.blr19c.falowp.bot.adapter.tg.message.receive.TelegramDecoder
import com.blr19c.falowp.bot.adapter.tg.message.receive.source
import com.blr19c.falowp.bot.adapter.tg.message.receive.user
import com.blr19c.falowp.bot.system.api.MessageTypeEnum
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.listener.events.GroupDecreaseEvent
import com.blr19c.falowp.bot.system.listener.events.GroupIncreaseEvent
import com.blr19c.falowp.bot.system.listener.events.RequestJoinGroupEvent
import com.blr19c.falowp.bot.system.plugin.PluginManagement
import tools.jackson.databind.JsonNode

/**
 * 平台更新与系统消息、事件的分发入口
 */
internal class TelegramDispatcher(
    private val me: TelegramUser,
    private val store: TelegramStore,
    private val decoder: TelegramDecoder
) {
    suspend fun dispatch(update: TelegramUpdate) {
        val payload = update.payload
        val message = when (update.type) {
            "edited_message", "edited_channel_post" -> TelegramMessage(payload)
            "callback_query" -> payload.get("message")?.let(::TelegramMessage)
            else -> update.message
        }
        val chat = message?.chat ?: when (update.type) {
            "my_chat_member", "chat_member", "chat_join_request", "message_reaction",
            "message_reaction_count", "chat_boost", "removed_chat_boost" -> payload.path("chat").decode<TelegramChat>()
            else -> null
        }
        when (update.type) {
            "my_chat_member" -> membership(requireNotNull(chat), payload, true)
            "chat_member" -> membership(requireNotNull(chat), payload, false)
            "message", "channel_post" -> deliver(requireNotNull(message))
        }
        val actor = actor(update, chat)
        val received = ReceiveMessage.empty().copy(
            id = message?.id?.toString().orEmpty(),
            sender = actor,
            source = chat?.source() ?: ReceiveMessage.Source.empty(),
            self = decoder.self(),
            adapter = ReceiveMessage.Adapter("TG", message ?: update)
        )
        val api = TGBotApi(received, TGApplication::class)
        api.publishEvent(TelegramUpdateEvent(received.source, actor, update))
        when (update.type) {
            "callback_query" -> api.publishEvent(
                TelegramCallbackEvent(
                    received.source, actor, payload.path("id").asString(),
                    payload.get("data")?.asString(), payload.get("inline_message_id")?.asString()
                )
            )
            "chat_join_request" -> if (received.group()) {
                api.publishEvent(
                    RequestJoinGroupEvent(received.source, actor, payload.path("bio").asString(""), actor.id, update.type)
                )
            }
        }
    }

    /**
     * 平台通知仅标识操作人。回调按钮使用点击者的权限，不使用按钮所在消息的发送者权限
     */
    private suspend fun actor(update: TelegramUpdate, chat: TelegramChat?): ReceiveMessage.User {
        val payload = update.payload
        payload.get("sender_chat")?.let {
            return ReceiveMessage.User.empty().copy(id = it.path("id").asString(), nickname = it.path("title").asString(""))
        }
        val node = payload.get("from") ?: payload.get("user") ?: return ReceiveMessage.User.empty()
        if (!node.has("first_name") || !node.has("id")) return ReceiveMessage.User.empty()
        val user = node.decode<TelegramUser>()
        return if (update.type == "callback_query") decoder.actor(user, chat) else user.user()
    }

    /**
     * 成员变动用于维护缓存，入退群通知由服务消息统一发布
     */
    private suspend fun membership(chat: TelegramChat, change: JsonNode, self: Boolean) {
        val member = change.path("new_chat_member")
        val present = when (member.path("status").asString()) {
            "creator", "administrator", "member" -> true
            "restricted" -> member.path("is_member").asBoolean(false)
            "left", "kicked" -> false
            else -> return
        }
        if (self) {
            if (present) store.remember(chat, null) else store.forget(chat.id)
            return
        }
        val user = member.path("user").decode<TelegramUser>()
        decoder.invalidateRole(chat.id, user.id)
        if (!present) store.removeMember(chat.id, user.id)
    }

    /**
     * 更新可接收消息的会话，仅普通新消息触发消息插件
     */
    private suspend fun deliver(message: TelegramMessage) {
        val chat = message.chat
        val raw = message.raw
        if (raw.has("migrate_to_chat_id")) {
            store.forget(chat.id)
            store.remember(TelegramChat(raw.path("migrate_to_chat_id").asLong(), "supergroup"), null)
            return
        }
        raw.get("migrate_from_chat_id")?.let { store.forget(it.asLong()) }
        val departed = raw.get("left_chat_member")?.decode<TelegramUser>()
        if (departed?.id == me.id) {
            store.forget(chat.id)
            return
        }
        if (departed != null) {
            decoder.invalidateRole(chat.id, departed.id)
            store.removeMember(chat.id, departed.id)
        }
        val sender = message.sender?.takeUnless { raw.has("sender_chat") }
        if (sender?.bot == true || sender?.id == me.id) return
        if (message.directTopicId == null) store.remember(chat, sender?.takeUnless { it.id == departed?.id })
        val received = decoder.decode(message) ?: return
        if (received.messageType != MessageTypeEnum.OTHER || message.location != null || message.contact != null) {
            PluginManagement.message(received, TGBotApi::class)
        }
        if (!received.group()) return
        if (!raw.has("new_chat_members") && !raw.has("left_chat_member")) return
        val api = TGBotApi(received, TGApplication::class)
        for (node in raw.path("new_chat_members")) {
            val user = node.decode<TelegramUser>().user()
            api.publishEvent(GroupIncreaseEvent(received.source, received.sender, user, "new_chat_members"))
        }
        if (departed != null) {
            api.publishEvent(GroupDecreaseEvent(received.source, received.sender, departed.user(), "left_chat_member"))
        }
    }
}
