package com.blr19c.falowp.bot.adapter.tg.event

import com.blr19c.falowp.bot.adapter.tg.api.TelegramUpdate
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.plugin.Plugin

/**
 * Telegram 平台更新，保留官方字段供插件扩展
 *
 * 普通消息仍交给消息插件，编辑、投票、内联查询等更新只发布事件
 * 未知来源不构造私聊会话，平台原文不参与日志输出
 */
class TelegramUpdateEvent(
    override val source: ReceiveMessage.Source,
    override val actor: ReceiveMessage.User,
    @Suppress("unused")
    val update: TelegramUpdate
) : Plugin.Listener.Event
