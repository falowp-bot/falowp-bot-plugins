package com.blr19c.falowp.bot.adapter.tg.scheduling

import com.blr19c.falowp.bot.adapter.tg.TGApplication
import com.blr19c.falowp.bot.adapter.tg.api.TGBotApi
import com.blr19c.falowp.bot.adapter.tg.api.TelegramChat
import com.blr19c.falowp.bot.adapter.tg.message.receive.source
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.scheduling.api.SchedulingBotApiSupport
import kotlin.reflect.KClass

/**
 * 仅对当前机器人已建立的会话提供定时任务和能力调用
 */
internal class TGBotApiSupport(private val session: TelegramSession) : SchedulingBotApiSupport {
    override fun adapterId(): String = TGApplication::class.java.name

    override fun botId(): String? = session.botId.takeIf { session.online }

    override suspend fun supportReceive(receiveId: String): Boolean {
        val chatId = receiveId.toLongOrNull() ?: return false
        return session.online && session.store.type(chatId) != null
    }

    override suspend fun bot(receiveId: String, originalClass: KClass<*>): TGBotApi {
        val chatId = receiveId.toLong()
        val type = checkNotNull(session.store.type(chatId)?.takeIf { session.online }) { "Telegram 会话不可用" }
        val chat = TelegramChat(chatId, type)
        val message = ReceiveMessage.empty().copy(
            source = chat.source(),
            sender = if (type == "private") ReceiveMessage.User.empty().copy(id = receiveId) else ReceiveMessage.User.empty(),
            self = session.self(),
            adapter = ReceiveMessage.Adapter("TG", chat)
        )
        return TGBotApi(message, originalClass)
    }
}
