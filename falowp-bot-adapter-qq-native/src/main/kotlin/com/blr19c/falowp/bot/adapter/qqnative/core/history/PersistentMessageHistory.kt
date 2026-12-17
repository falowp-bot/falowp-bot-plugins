package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.mapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.time.Duration

/**
 * 统一消息原文的序列化、过期判断和清理周期
 */
internal abstract class PersistentMessageHistory(retentionDays: Int) : MessageHistory {

    private val retentionMillis = Duration.ofDays(retentionDays.toLong()).toMillis()
    private val lock = Mutex()
    private var nextCleanup = 0L

    protected abstract fun find(account: String, message: String, since: Long): List<HistoryKey>

    protected abstract fun delete(scope: HistoryScope)

    override suspend fun clear(scope: HistoryScope) = withContext(Dispatchers.IO) {
        lock.withLock { delete(scope) }
    }

    protected abstract fun read(hash: String, since: Long): ByteArray?

    protected abstract fun write(key: HistoryKey, bytes: ByteArray, time: Long, pruneBefore: Long?)

    override suspend fun find(account: String, message: String): List<HistoryKey> = withContext(Dispatchers.IO) {
        lock.withLock {
            find(account, message, System.currentTimeMillis() - retentionMillis)
        }
    }

    override suspend fun get(key: HistoryKey): JsonNode? = withContext(Dispatchers.IO) {
        lock.withLock {
            read(key.hash, System.currentTimeMillis() - retentionMillis)?.let { mapper.readTree(it) }
        }
    }

    override suspend fun put(key: HistoryKey, message: JsonNode) = withContext(Dispatchers.IO) {
        lock.withLock {
            val time = System.currentTimeMillis()
            val pruneBefore = if (time >= nextCleanup) time - retentionMillis else null
            write(key, mapper.writeValueAsBytes(message), time, pruneBefore)
            if (pruneBefore != null) nextCleanup = time + Duration.ofHours(1).toMillis()
        }
    }
}
