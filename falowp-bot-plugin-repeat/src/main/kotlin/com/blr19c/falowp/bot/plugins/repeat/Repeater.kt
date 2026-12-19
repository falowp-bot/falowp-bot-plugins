package com.blr19c.falowp.bot.plugins.repeat

import com.blr19c.falowp.bot.plugins.repeat.service.*
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.listener.events.NudgeEvent
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.event.eventListener
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.message.message
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicLong

/**
 * 连续相同消息达到阈值时复读一次
 */
@Plugin(
    name = "复读机",
    tag = "聊天",
    desc = "连续收到相同的消息时，自动复读一次",
    helpRegex = """复读|自动复读(?:机)?"""
)
class Repeater : PluginLifecycle, Log, HelpProvider {
    override val help
        get() = help(accent = 0x3567C4) {
            val rules = checkNotNull(runtime).settings
            val scope = if (rules.privateEnabled && !rules.distinctUsers) "群聊和私聊" else "群聊"
            val condition = if (rules.distinctUsers) {
                "至少 ${rules.threshold} 位不同用户接连发送相同内容"
            } else {
                "连续收到 ${rules.threshold} 条相同消息"
            }
            hero("复读机", "$scope · 同一段内容连续出现时只复读一次")
            section("触发条件") {
                item("连续计数", condition)
                item("计数间隔", "复读前，两条消息相隔 ${rules.expirySeconds} 秒或更久就从头计数")
                item("再次复读", "复读后，只有换了内容才会重新计数")
            }
            badges("文字", "图片", "表情", "提及", if (rules.nudgeEnabled) "戳一戳" else "")
        }

    private val nextWarning = AtomicLong()

    @Volatile
    private var runtime: Runtime? = Runtime(RepeatSettings())

    /**
     * 同一次启用使用一致的配置和会话状态
     */
    private class Runtime(val settings: RepeatSettings) {
        val engine = RepeatEngine<SendMessageChain>(
            settings.threshold,
            settings.distinctUsers,
            settings.expirySeconds * 1_000_000_000L,
            settings.historyCapacity,
            settings.pendingCapacity
        )
    }

    private val repeater = message(terminateEvent = false) {
        val current = runtime ?: return@message
        (val sender, val self, val source, val id, val messageType, val content) = receiveMessage
        if (sender.id == self.id) return@message
        process(current, source, sender.id, id.ifBlank { null }) {
            if (messageType == MessageTypeEnum.MESSAGE) RepeatContent.message(content) else null
        }
    }

    private val nudgeListener = eventListener<NudgeEvent> { (val actor, val source, val target) ->
        val current = runtime ?: return@eventListener
        val selfId = receiveMessage.self.id
        if (actor.id == selfId) return@eventListener
        process(current, source, actor.id, null) {
            // 被戳时中断当前复读计数，避免跟着戳自己
            if (!current.settings.nudgeEnabled || target.id.isBlank() || target.id == selfId) return@process null
            RepeatContent.nudge(target.id)
        }
    }

    /**
     * 普通消息和戳一戳共用会话串行处理，失败时限频记录日志
     */
    private suspend fun BotApi.process(
        current: Runtime,
        source: ReceiveMessage.Source,
        sender: String,
        messageId: String?,
        prepare: suspend () -> RepeatMessage<SendMessageChain>?
    ) {
        if (source.type != SourceTypeEnum.GROUP && source.type != SourceTypeEnum.PRIVATE) return
        if (source.type == SourceTypeEnum.PRIVATE && !current.settings.privateEnabled) return
        val session = RepeatSession(receiveMessage.adapter.id, receiveMessage.self.id, source.type, source.id)
        if (listOf(session.adapter, session.bot, session.source, sender).any { it.isBlank() || it.length > 128 }) return
        try {
            val accepted = current.engine.accept(session, sender, messageId, prepare) { content ->
                if (source.type == SourceTypeEnum.GROUP) sendGroup(content, sourceId = source.id)
                else sendPrivate(content, sourceId = source.id)
            }
            if (!accepted) warn("复读处理容量已满，当前会话未完成的计数已重置")
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            warn("复读处理失败：${ex.javaClass.simpleName}")
        }
    }

    /**
     * 一分钟最多记录一次告警
     */
    private fun warn(message: String) {
        val now = System.nanoTime()
        val next = nextWarning.get()
        if ((next == 0L || now - next >= 0) && nextWarning.compareAndSet(next, now + 60_000_000_000L)) {
            log().warn(message)
        }
    }

    /**
     * 停用时释放会话状态
     */
    override suspend fun onDisable() {
        val previous = runtime
        runtime = null
        previous?.engine?.clear()
    }

    /**
     * 启用时重新读取配置并开始新的复读计数
     */
    override suspend fun onEnable() {
        runtime = Runtime(RepeatSettings())
        nextWarning.set(0)
    }

    init {
        repeater.register()
        nudgeListener.register()
    }
}
