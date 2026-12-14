package com.blr19c.falowp.bot.adapter.tg.runtime

import com.blr19c.falowp.bot.adapter.tg.api.TelegramUpdate
import com.blr19c.falowp.bot.adapter.tg.event.TelegramDispatcher
import com.blr19c.falowp.bot.system.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import tools.jackson.core.JacksonException
import kotlin.time.Duration.Companion.seconds

/**
 * 在一个轮询窗口内并行分发不同会话的更新，同一会话的更新按到达顺序处理
 * 仅轮询协程操作队列，工作协程不修改进度
 */
internal class TelegramUpdateQueue(
    private val scope: CoroutineScope,
    private val dispatcher: TelegramDispatcher,
    private val updates: List<String>
) : Log {
    private val slots = Semaphore(6)
    private val pending = linkedMapOf<Long, Deferred<Unit>>()
    private val tails = mutableMapOf<Long, Deferred<Unit>>()

    val empty: Boolean get() = pending.isEmpty()

    fun submit(batch: List<TelegramUpdate>) {
        for (update in batch) {
            if (pending.size == WINDOW) break
            if (update.id in pending) continue
            val payload = update.payload
            val message = if (update.type == "callback_query") payload.path("message") else payload
            val chat = message.path("chat").get("id")?.asLong()
            val previous = chat?.let(tails::get)
            val task = scope.async {
                previous?.await()
                if (update.type in updates) dispatch(update)
            }
            pending[update.id] = task
            if (chat != null) tails[chat] = task
        }
    }

    /**
     * 仅确认连续完成的更新。窗口未满时允许再次拉取，跳过平台重复返回的在途更新
     */
    suspend fun drain(acknowledge: suspend (Long) -> Unit) {
        while (pending.isNotEmpty()) {
            val [id, task] = pending.entries.first()
            if (pending.size == WINDOW) task.await()
            else if (withTimeoutOrNull(1.seconds) { task.await() } == null) break
            acknowledge(id + 1)
            pending.remove(id, task)
        }
        tails.values.removeIf { it.isCompleted }
    }

    private suspend fun dispatch(update: TelegramUpdate) {
        var seconds = 1L
        while (true) {
            try {
                slots.withPermit { dispatcher.dispatch(update) }
                return
            } catch (_: JacksonException) {
                log().warn("跳过无法解析的 Telegram 更新，编号={}", update.id)
                return
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                log().warn("Telegram 更新分发失败，编号={}，原因={}，{} 秒后重试", update.id, ex.javaClass.simpleName, seconds)
                delay(seconds.seconds)
                seconds = minOf(60, seconds * 2)
            }
        }
    }

    private companion object {
        const val WINDOW = 100
    }
}
