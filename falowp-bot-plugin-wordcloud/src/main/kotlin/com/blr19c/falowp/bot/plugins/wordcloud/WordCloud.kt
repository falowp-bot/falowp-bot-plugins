package com.blr19c.falowp.bot.plugins.wordcloud

import com.blr19c.falowp.bot.plugins.wordcloud.event.WordCloudEvent
import com.blr19c.falowp.bot.plugins.wordcloud.hook.WordCloudSegmentHook
import com.blr19c.falowp.bot.plugins.wordcloud.service.*
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.listener.events.GreetingEvent
import com.blr19c.falowp.bot.system.listener.hooks.ReceiveMessageHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.event.eventListener
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.hook.withPluginHook
import com.blr19c.falowp.bot.system.pluginConfigListProperty
import com.blr19c.falowp.bot.system.resource.toMediaResource
import kotlinx.coroutines.*
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.hours

/**
 * 用户消息词云，完整会话隔离、批量记录和逐会话发送
 */
@Plugin(name = "词云", desc = "晚安时发送当前会话的当天词云")
class WordCloud : PluginLifecycle, Log, HelpProvider {
    override val help = help(accent = 0x6B48B6) {
        hero("今日词云", "晚安时，看看大家今天常用的词")
        section("生成方式") {
            item("按会话统计", "群聊和私聊分别统计，只使用当天的文字内容。")
            item("自动发送", "晚安事件触发后，过滤屏蔽词，将词云发回原会话。没有可用词时跳过。")
        }
        note("消息较多时会截取部分内容统计，并在发送时标明。")
    }

    private val store = WordCloudStore()
    private val statistics = WordCloudStatistics(store)
    private val generation = WordCloudGeneration(store)
    private var settings = WordCloudSettings()
    private val dropped = AtomicLong()

    @Volatile
    private var recorder: WordCloudRecorder? = newRecorder()
    private var maintenance = startMaintenance()

    /**
     * 创建本次启用使用的记录队列
     */
    private fun newRecorder(): WordCloudRecorder {
        return WordCloudRecorder(settings.queueCapacity, store::append) {
            log().error("词云写入重试失败，记录器已停止；重新启用插件后恢复记录", it)
        }
    }

    /**
     * 清理任务独立于晚安发送，停用时随插件一起取消
     */
    private fun startMaintenance(): Job {
        return CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                try {
                    generation.cleanup(earliestDate())
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    log().error("词云历史记录清理失败", ex)
                }
                delay(1.hours)
            }
        }
    }

    /**
     * 保留天数包含今天
     */
    private fun earliestDate(): LocalDate {
        return LocalDate.now().minusDays(settings.retentionDays.toLong() - 1)
    }

    private val receive = beforeHook<ReceiveMessageHook> { (val message = receiveMessage) ->
        val day = LocalDate.now()
        if (message.source.type !in setOf(SourceTypeEnum.GROUP, SourceTypeEnum.PRIVATE)) return@beforeHook
        if (message.content.message.isBlank() || message.source.id.isBlank() || message.self.id.isBlank()) return@beforeHook
        if (message.sender.id.isBlank() || message.sender.id == message.self.id) return@beforeHook
        val adapter = AdapterApplication.targetOrNull(message)?.adapterId
        if (adapter == null) {
            recordDropped("无法唯一定位机器人账号")
            return@beforeHook
        }
        val session = WordCloudSession(adapter, message.self.id, message.source.id, message.source.type)
        if (listOf(adapter, session.bot, session.source).any { it.length > 128 }) {
            recordDropped("会话标识超过长度限制")
            return@beforeHook
        }
        val key = digest(session.key + ":" + message.id.ifBlank { UUID.randomUUID().toString() })
        val record = WordCloudRecord(session, day, key, message.content.message.take(settings.maxMessageChars))
        val writer = recorder ?: return@beforeHook
        if (!writer.offer(record)) {
            recordDropped("写入队列已满或不可用")
        }
    }

    /**
     * 对未记录的消息输出限频告警，避免高峰时重复刷屏
     */
    private fun recordDropped(reason: String) {
        val count = dropped.incrementAndGet()
        if (count == 1L || count % 100 == 0L) {
            log().warn("词云消息未记录，原因:{}，本次启用累计{}条", reason, count)
        }
    }

    private val greeting = eventListener<GreetingEvent> { [_, goodNight] ->
        if (goodNight) publishEvent(WordCloudEvent())
    }

    private val cloud = eventListener<WordCloudEvent> { event ->
        if (event.date < earliestDate() || event.date > LocalDate.now()) return@eventListener
        val writer = recorder ?: return@eventListener
        generation.run(
            day = event.date,
            prepare = { writer.flush() },
            send = { session -> generate(session, event.date) },
            failure = { session, ex ->
                log().error("词云生成或发送失败，会话=${session.key}，日期=${event.date}", ex)
            }
        )
    }

    /**
     * 分页统计一个会话，完成过滤和绘制后通过明确的机器人账号发送
     */
    private suspend fun BotApi.generate(session: WordCloudSession, day: LocalDate): Boolean {
        (val countedWords = words, val limited) = withContext(Dispatchers.Default) {
            statistics.count(session, day, settings.maxMessages, settings.maxTotalChars, settings.maxVocabulary)
        }
        val words = countedWords.toMutableMap()
        withPluginHook(this, WordCloudSegmentHook(words)) {
            pluginConfigListProperty("blockWords") { emptyList() }.forEach(words::remove)
        }
        val image = withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            WordCloudRenderer.render(words) { context.ensureActive() }?.toMediaResource()
        } ?: return false
        val target = BotTarget(session.adapter, session.bot, session.source)
        val bot = AdapterApplication.resolveBot(target, WordCloud::class)
        val title = if (limited) "$day 词云（消息较多，已截取部分内容统计）" else "$day 词云"
        val message = SendMessage {
            text(title)
            image(image)
        }
        if (session.type == SourceTypeEnum.GROUP) {
            bot.sendGroup(message, sourceId = session.source)
        } else {
            bot.sendPrivate(message, sourceId = session.source)
        }
        return true
    }

    /**
     * 停止维护任务，拒绝新记录并等待已接收的消息保存完成
     */
    override suspend fun onDisable() {
        maintenance.cancelAndJoin()
        val previous = recorder
        recorder = null
        previous?.close()
    }

    /**
     * 重新读取配置并恢复记录和维护任务
     */
    override suspend fun onEnable() {
        settings = WordCloudSettings()
        dropped.set(0)
        recorder = newRecorder()
        maintenance = startMaintenance()
    }

    init {
        receive.register()
        greeting.register()
        cloud.register()
    }
}
