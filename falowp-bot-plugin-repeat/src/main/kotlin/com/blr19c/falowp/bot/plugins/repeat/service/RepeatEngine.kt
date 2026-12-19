package com.blr19c.falowp.bot.plugins.repeat.service

import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val pendingCapacity: Int
) {

    private val active = mutableMapOf<RepeatSession, Session>()
    private val history = LinkedHashMap<RepeatSession, Session>()
    private var pending = 0

    /**
     * 处理中的会话独立排队，空闲后才参与淘汰。丢失消息只中断本会话未完成的计数
     */
    private class Session {
        val mutex = Mutex()
        val recent = LinkedHashMap<String, Long>()
        var pending = 0
        var generation = 0L
        var streak: Streak? = null
    }

    /**
     * 连续内容只保存摘要，触发后释放发送人记录
     */
    private class Streak(val signature: String) {
        val senders = mutableSetOf<String>()
        var lastSeen = 0L
        var count = 0
    }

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
        val state: Session
        val generation: Long
        synchronized(active) {
            if (pending >= pendingCapacity) {
                (active[session] ?: history[session])?.interrupt()
                return false
            }
            state = active.getOrPut(session) { history.remove(session) ?: Session() }
            generation = state.generation
            state.pending++
            pending++
        }
        try {
            state.mutex.withLock {
                val now = System.nanoTime()
                if (messageId != null && state.duplicate(messageId, now)) return@withLock
                val message = try {
                    prepare()
                } catch (ex: Exception) {
                    synchronized(active) {
                        if (state.streak?.count != threshold) state.streak = null
                    }
                    throw ex
                }
                val triggered = synchronized(active) {
                    generation == state.generation && state.record(message?.signature, sender, now)
                }
                // 发送超时也可能已经送达，先记下触发结果，同一轮只尝试一次
                if (triggered && message != null) send(message.content)
            }
            return true
        } finally {
            synchronized(active) {
                pending--
                state.pending--
                if (state.pending == 0 && active.remove(session, state)) {
                    history[session] = state
                    if (history.size > capacity) history.remove(history.keys.first())
                }
            }
        }
    }

    /**
     * 过滤乱序重投的消息，避免旧消息打断当前连续内容
     */
    private fun Session.duplicate(id: String, now: Long): Boolean {
        val seen = recent[id]
        if (seen != null && now - seen < expiryNanos) return true
        recent.remove(id)
        recent[id] = now
        if (recent.size > 16) recent.remove(recent.keys.first())
        return false
    }

    /**
     * 时间窗口只限制触发前的计数，复读后等内容变化再开始下一轮
     */
    private fun Session.record(signature: String?, sender: String, now: Long): Boolean {
        if (signature == null) {
            streak = null
            return false
        }
        val previous = streak?.takeIf { it.signature == signature }
        if (previous?.count == threshold) return false
        val current = previous?.takeIf { now - it.lastSeen < expiryNanos }
            ?: Streak(signature).also { streak = it }
        current.lastSeen = now
        if (distinctUsers && !current.senders.add(sender)) return false
        current.count++
        if (current.count < threshold) return false
        current.senders.clear()
        return true
    }

    private fun Session.interrupt() {
        generation++
        if (streak?.count != threshold) streak = null
    }

    /**
     * 清除本次启用期间的历史状态，已排队的旧消息不再触发复读
     */
    fun clear() = synchronized(active) {
        active.values.forEach { it.interrupt() }
        active.clear()
        history.clear()
    }
}
