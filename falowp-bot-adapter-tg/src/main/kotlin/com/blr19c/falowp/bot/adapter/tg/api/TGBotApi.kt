package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.adapter.tg.TGApplication
import com.blr19c.falowp.bot.adapter.tg.message.send.TelegramSender
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.BotSelf
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.listener.events.SendMessageEvent
import com.blr19c.falowp.bot.system.listener.hooks.SendMessageHook
import com.blr19c.falowp.bot.system.plugin.hook.withPluginHook
import kotlinx.coroutines.CancellationException
import kotlin.reflect.KClass

/**
 * Telegram 机器人接口。系统的合并转发按消息链顺序发送，转发已有消息使用 [TelegramClient.forwardMessage]
 */
class TGBotApi(receiveMessage: ReceiveMessage, originalClass: KClass<*>) : BotApi(receiveMessage, originalClass) {
    private val session
        get() = TGApplication.session(receiveMessage.self.id)

    /**
     * 当前机器人使用的官方 API 客户端，生命周期由适配器管理
     */
    val client: TelegramClient
        get() = session.client

    /**
     * 定时调用没有原始平台消息
     */
    val message: TelegramMessage?
        get() = receiveMessage.adapter.data as? TelegramMessage

    override suspend fun self(): BotSelf = session.self()

    override suspend fun sendAllGroup(vararg sendMessageChain: SendMessageChain, reference: Boolean, forward: Boolean) {
        var failure: Exception? = null
        for (id in session.store.groups()) {
            try {
                send(id, reference, sendMessageChain)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (failure == null) failure = ex else failure.addSuppressed(ex)
            }
        }
        failure?.let { throw it }
    }

    override suspend fun sendGroup(
        vararg sendMessageChain: SendMessageChain,
        sourceId: String,
        reference: Boolean,
        forward: Boolean
    ) {
        val id = sourceId.toLong()
        require(id < 0) { "Telegram 群组或频道 ID 必须为负数" }
        send(id, reference, sendMessageChain)
    }

    override suspend fun sendPrivate(
        vararg sendMessageChain: SendMessageChain,
        sourceId: String,
        reference: Boolean,
        forward: Boolean
    ) {
        val id = sourceId.toLong()
        require(id > 0) { "Telegram 私聊 ID 必须为正数" }
        send(id, reference, sendMessageChain)
    }

    /**
     * 发送 Telegram 原生消息，经过系统发送钩子，按实际发送顺序返回消息 ID
     */
    suspend fun send(reference: Boolean = false, block: TelegramMessageBuilder.() -> Unit): List<Long> {
        val chatId = receiveMessage.source.id.toLong()
        val chain = TelegramMessageBuilder(chatId).apply(block).build()
        val hook = SendMessageHook(mutableListOf(chain))
        var ids: List<Long>? = null
        withPluginHook(this, hook) {
            val messages = hook.sendMessageChain.toList()
            val sender = sender(chatId, reference)
            sender.prepare(messages)
            publishEvent(SendMessageEvent(messages, reference, false))
            ids = sender.execute()
        }
        return checkNotNull(ids) { "Telegram 消息被发送钩子拦截" }
    }

    private suspend fun send(chatId: Long, reference: Boolean, chains: Array<out SendMessageChain>) {
        val sender = sender(chatId, reference)
        sender.prepare(chains.toList())
        sender.execute()
    }

    private fun sender(chatId: Long, reference: Boolean): TelegramSender {
        val current = session
        val sameChat = receiveMessage.source.id == chatId.toString()
        val target = message?.takeIf { sameChat && it.chat.id == chatId }?.target(reference) ?: TelegramTarget(chatId)
        return TelegramSender(current.client, current.store, target)
    }
}

/**
 * 获取当前 Telegram 消息对应的机器人接口
 */
fun BotApi.tg(): TGBotApi {
    require(receiveMessage.adapter.id == "TG") { "当前消息不属于 Telegram" }
    return this as? TGBotApi ?: TGBotApi(receiveMessage, originalClass)
}
