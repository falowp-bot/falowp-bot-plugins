package com.blr19c.falowp.bot.plugins.user.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 用户消息同步，资料变化立即保存，重复发言按间隔更新活跃时间
 * 使用最近保存的资料快照合并重复写入
 */
internal class UserSynchronizer(
    private val save: suspend (UserObservation) -> Unit,
    private val intervalNanos: Long,
    private val capacity: Int
) {

    private data class Entry(val observation: UserObservation, val savedAt: Long)

    private val locks = Array(64) { Mutex() }
    private val cache = LinkedHashMap<String, Entry>(16, 0.75f, true)

    init {
        require(intervalNanos > 0 && capacity > 0) { "同步间隔和缓存容量必须大于0" }
    }

    /**
     * 同一用户串行保存，失败时不写入缓存，使下一条消息可以重试
     */
    suspend fun observe(observation: UserObservation) {
        val identityKey = observation.identity.key()
        val key = userKey(identityKey, observation.conversation.key())
        val lock = locks[(identityKey.hashCode() and Int.MAX_VALUE) % locks.size]
        lock.withLock {
            val now = System.nanoTime()
            val previous = synchronized(cache) { cache[key] }
            if (previous != null) {
                if (observation.time < previous.observation.time) return
                if (now - previous.savedAt < intervalNanos && unchanged(previous.observation, observation)) return
            }
            save(observation)
            val merged = observation.copy(
                nickname = observation.nickname.ifBlank { previous?.observation?.nickname.orEmpty() },
                avatarUrl = observation.avatarUrl ?: previous?.observation?.avatarUrl
            )
            synchronized(cache) {
                cache[key] = Entry(merged, System.nanoTime())
                while (cache.size > capacity) {
                    val eldest = cache.keys.first()
                    cache.remove(eldest)
                }
            }
        }
    }

    /**
     * 空字段不表示删除，避免不完整消息引发重复写入
     */
    private fun unchanged(previous: UserObservation, current: UserObservation): Boolean {
        return (current.nickname.isBlank() || current.nickname == previous.nickname) &&
                (current.avatarUrl == null || current.avatarUrl == previous.avatarUrl) && current.role == previous.role
    }
}
