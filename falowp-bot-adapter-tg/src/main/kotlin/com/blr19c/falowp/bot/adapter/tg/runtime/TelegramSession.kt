package com.blr19c.falowp.bot.adapter.tg.runtime

import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.adapter.tg.api.TelegramException
import com.blr19c.falowp.bot.adapter.tg.api.TelegramUser
import com.blr19c.falowp.bot.adapter.tg.capability.TelegramCapabilities
import com.blr19c.falowp.bot.adapter.tg.database.TelegramCursor
import com.blr19c.falowp.bot.adapter.tg.database.TelegramStore
import com.blr19c.falowp.bot.adapter.tg.event.TelegramDispatcher
import com.blr19c.falowp.bot.adapter.tg.message.receive.TelegramDecoder
import com.blr19c.falowp.bot.adapter.tg.scheduling.TGBotApiSupport
import com.blr19c.falowp.bot.system.Log
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 单次登录的运行资源，重启后不复用旧账号的连接、缓存或轮询任务
 */
internal class TelegramSession(
    val client: TelegramClient,
    val store: TelegramStore,
    me: TelegramUser,
    config: TelegramConfig
) : Log {
    val botId = me.id.toString()
    val support = TGBotApiSupport(this)
    val capabilities = TelegramCapabilities(this)

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO)
    private val timeout = config.pollingSeconds
    private val media = TelegramMedia(client, config.retentionMinutes)
    private val decoder = TelegramDecoder(client, store, media, me)
    private val dispatcher = TelegramDispatcher(me, store, decoder)
    private val updates = config.updates

    @Volatile
    var online = true
        private set

    suspend fun self() = decoder.self()

    fun start(cursor: TelegramCursor?) {
        scope.launch { poll(cursor) }
        scope.launch {
            while (isActive) {
                delay(1.minutes)
                media.cleanup()
            }
        }
    }

    suspend fun stop() {
        job.cancelAndJoin()
        online = false
        client.close()
        media.cleanup(stop = true)
    }

    /**
     * 交给系统后再记录下一条更新的位置。数据源故障保留当前位置，平台限流遵循 retry_after
     */
    private suspend fun poll(initial: TelegramCursor?) {
        val queue = TelegramUpdateQueue(scope, dispatcher, updates)
        var cursor = initial
        var backoff = 1L
        while (currentCoroutineContext().isActive) {
            try {
                queue.drain { cursor = acknowledge(it) }
                val offset = cursor?.offset()
                val batch = client.getUpdates(offset, if (queue.empty) timeout else 0, allowedUpdates = updates)
                online = true
                queue.submit(batch.filter { it.id >= (offset ?: 0) })
                backoff = 1
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                online = false
                val error = ex as? TelegramException
                val seconds = maxOf(backoff, error?.retryAfter ?: 0)
                log().warn("Telegram 轮询失败，原因={}，{} 秒后重试", error?.message ?: ex.javaClass.simpleName, seconds)
                delay(seconds.seconds)
                backoff = minOf(60, backoff * 2)
            }
        }
    }

    /**
     * 更新已经分发时仅重试进度写入，避免数据库短暂不可用导致同一条指令被重复执行
     */
    private suspend fun acknowledge(next: Long): TelegramCursor {
        var seconds = 1L
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val cursor = store.acknowledge(next)
                online = true
                return cursor
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                online = false
                log().warn("Telegram 轮询进度保存失败，原因={}，{} 秒后重试", ex.javaClass.simpleName, seconds)
                delay(seconds.seconds)
                seconds = minOf(60, seconds * 2)
            }
        }
    }
}
