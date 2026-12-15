package com.blr19c.falowp.bot.adapter.tg.capability

import com.blr19c.falowp.bot.adapter.tg.TGApplication
import com.blr19c.falowp.bot.adapter.tg.api.TGBotApi
import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.adapter.tg.api.TelegramMessageBuilder
import com.blr19c.falowp.bot.adapter.tg.api.TelegramTarget
import com.blr19c.falowp.bot.adapter.tg.api.tg
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.capability.core.annotatedCapabilities
import com.blr19c.falowp.bot.system.plugin.registerAll
import com.blr19c.falowp.bot.system.plugin.unregisterAll

/**
 * 注解由 system 解析，注册和注销跟随当前机器人会话
 */
internal class TelegramCapabilities(session: TelegramSession) {
    private val registrations = listOf(
        TelegramChatCapabilities(session), TelegramMessageCapabilities(session),
        TelegramInteractionCapabilities(session), TelegramAccountCapabilities(session)
    ).flatMap { annotatedCapabilities(it, TGApplication::class, it::available) }

    fun register() {
        registrations.registerAll()
    }

    fun unregister() {
        registrations.unregisterAll()
    }
}

/**
 * 只允许操作可信上下文选中的机器人和会话，主动调用不接受业务参数切换目标
 */
@CapabilityCategory("Telegram")
internal abstract class TelegramCapabilityGroup(private val session: TelegramSession) {
    protected open fun permits(context: CapabilityContext, chatId: Long): Boolean = true

    fun available(context: CapabilityContext): Boolean {
        if (!session.online) return false
        val adapterId = session.support.adapterId()
        val selected = context.target ?: context.botApi?.receiveMessage?.let { (val adapter, val self, val source) ->
            if (adapter.id != "TG" || self.id != session.botId || source.id.isBlank()) return false
            BotTarget(adapterId, self.id, source.id)
        }
        fun matches(target: BotTarget): Boolean {
            val chat = target.sourceId.toLongOrNull() ?: return false
            return target.adapterId == adapterId && target.botId == session.botId &&
                    chat != 0L && target.sourceId == chat.toString() && permits(context, chat)
        }
        if (selected != null) return matches(selected) && context.allowedTargets?.contains(selected) != false
        if (context.identity.type != CapabilityIdentity.Type.SERVICE) return false
        return context.allowedTargets?.any(::matches) ?: true
    }

    protected suspend fun <T> CapabilityContext.telegram(block: suspend TelegramClient.(TelegramTarget) -> T): T {
        val bot = current()
        val chat = bot.receiveMessage.source.id.toLong()
        val target = bot.message?.takeIf { it.chat.id == chat }?.target() ?: TelegramTarget(chat)
        return block(session.client, target)
    }

    protected suspend fun CapabilityContext.sendTelegram(block: TelegramMessageBuilder.() -> Unit): List<Long> {
        return current().send(block = block)
    }

    private suspend fun CapabilityContext.current(): TGBotApi {
        val bot = resolveBotApi(TGApplication::class).tg()
        (val id, val type) = bot.receiveMessage.source
        check(bot.client === session.client && session.online) { "Telegram 机器人会话已失效" }
        val chat = requireNotNull(id.toLongOrNull()) { "必须指定 Telegram 会话" }
        checkTarget(id)
        require(type == if (chat < 0) SourceTypeEnum.GROUP else SourceTypeEnum.PRIVATE) { "会话类型不匹配" }
        if (!permits(this, chat)) throw SecurityException("当前调用范围不允许执行此 Telegram 操作")
        return bot
    }

    protected fun Long.positiveId(): Long = also { require(it > 0) { "Telegram 标识必须为正整数" } }
}
