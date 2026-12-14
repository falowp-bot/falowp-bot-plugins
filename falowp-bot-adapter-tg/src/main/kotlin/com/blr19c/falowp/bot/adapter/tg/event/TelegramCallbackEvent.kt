package com.blr19c.falowp.bot.adapter.tg.event

import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.adapter.tg.api.answerCallbackQuery
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.plugin.Plugin

/**
 * Telegram 按钮点击事件，回调数据由客户端提供，业务操作仍需校验点击者及上下文
 * 通过 [TelegramClient.answerCallbackQuery] 应答，内联消息可能没有对应的会话
 */
class TelegramCallbackEvent(
    override val source: ReceiveMessage.Source,
    override val actor: ReceiveMessage.User,
    val id: String,
    val data: String?,
    @Suppress("unused")
    val inlineMessageId: String?
) : Plugin.Listener.Event
