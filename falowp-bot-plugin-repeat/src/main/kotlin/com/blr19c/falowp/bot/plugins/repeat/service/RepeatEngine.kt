package com.blr19c.falowp.bot.plugins.repeat.service

import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

/**
 * 按适配器、机器人及来源类型区分会话
 */
internal data class RepeatSession(val adapter: String, val bot: String, val type: SourceTypeEnum, val source: String)

/**
 * 本次消息的内容摘要和待发送内容
 */
internal data class RepeatMessage<T>(val signature: String, val content: T)

/**
 * 会话复读状态，同一会话的比较、计数和发送串行执行
 */
internal class RepeatEngine<T>(
    private val threshold: Int,
    private val distinctUsers: Boolean,
    private val expiryNanos: Long,
    private val capacity: Int,
    pendingCapacity: Int
) {

    private val locks = Array(16) { Mutex() }
    private val permits = Semaphore(pendingCapacity)
    private val epoch = AtomicLong()
    private val history = LinkedHashMap<RepeatSession, State>(16, 0.75f, true)

    /**
     * 仅保存内容摘要及计数，发送成功后标记本轮已复读
     */
    private data class State(
        val signature: String,
        val epoch: Long,
        var lastSeen: Long,
        var messageId: String?,
        var count: Int = 0,
        val senders: MutableSet<String> = mutableSetOf(),
        var repeated: Boolean = false
    )

    /**
     * 接收消息并执行复读，返回 false 表示处理容量已满
     * prepare 返回 null 时中断当前会话的连续计数
     */
    suspend fun accept(
        session: RepeatSession,
        sender: String,
        messageId: String?,
        prepare: suspend () -> RepeatMessage<T>?,
        send: suspend (T) -> Unit
    ): Boolean {
        if (!permits.tryAcquire()) {
            // 丢失事件后使已有计数失效，避免跨过缺失消息继续累计
            epoch.incrementAndGet()
            return false
        }
        val acceptedEpoch = epoch.get()
        try {
            locks[(session.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
                val now = System.nanoTime()
                val previous = synchronized(history) { history[session] }
                if (messageId != null && previous?.messageId == messageId && previous.epoch == acceptedEpoch &&
                    now - previous.lastSeen < expiryNanos) return@withLock
                val message = try {
                    prepare()
                } catch (ex: Exception) {
                    synchronized(history) { history.remove(session) }
                    throw ex
                }
                if (message == null || acceptedEpoch != epoch.get()) {
                    synchronized(history) { history.remove(session) }
                    return@withLock
                }
                val state = if (previous == null || previous.signature != message.signature ||
                    previous.epoch != acceptedEpoch || now - previous.lastSeen >= expiryNanos) {
                    State(message.signature, acceptedEpoch, now, messageId)
                } else previous
                state.lastSeen = now
                state.messageId = messageId
                if (state.count < threshold && (!distinctUsers || state.senders.add(sender))) state.count++
                synchronized(history) {
                    history[session] = state
                    while (history.size > capacity) history.remove(history.keys.first())
                }
                if (state.count >= threshold && !state.repeated) {
                    send(message.content)
                    state.repeated = true
                }
            }
            return true
        } finally {
            permits.release()
        }
    }

    /**
     * 清除本次启用期间的历史状态
     */
    fun clear() {
        epoch.incrementAndGet()
        synchronized(history) { history.clear() }
    }
}
