package com.blr19c.falowp.bot.adapter.qqnative.core.session

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.StateRecord
import com.blr19c.falowp.bot.system.Log
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * 持有数据目录独占锁的进程维护当前账号的连续在线起点。
 * 重启时先恢复原记录，存储暂不可用时保留首次上线时间，等待连接检查时重试。
 */
internal class OnlinePeriod(private val record: StateRecord) : Log {
    private var account: String? = null
    private var since = 0L
    private var restorePending = true
    private var failedAt: TimeSource.Monotonic.ValueTimeMark? = null

    val retryDue: Boolean
        @Synchronized get() = failedAt?.let { it.elapsedNow() >= 1.minutes } == true

    @Synchronized
    fun online(accountId: String, now: Long = System.currentTimeMillis()): Long {
        if (account != accountId || since !in 1..now) {
            account = accountId
            since = now
        } else if (failedAt == null) return since

        try {
            val saved = if (restorePending) readSince(accountId) else null
            restorePending = false
            if (saved != null && saved in 1..since) {
                since = saved
            } else {
                record.write("$accountId:$since".toByteArray())
            }
            failedAt = null
        } catch (error: Exception) {
            failedAt = TimeSource.Monotonic.markNow()
            log().warn("QQNative 连续在线记录同步失败，将在连接正常时重试", error)
        }
        return since
    }

    private fun readSince(accountId: String): Long? {
        val value = record.read()?.decodeToString() ?: return null
        if (!value.startsWith("$accountId:")) return null
        return value.substringAfter(':').toLongOrNull()
    }

    @Synchronized
    fun disconnected() {
        //即使清理失败，本次进程也不能再恢复断线前的记录
        restorePending = false
        account = null
        since = 0L
        failedAt = null
        try {
            record.delete()
        } catch (error: Exception) {
            log().warn("QQNative 连续在线记录清理失败", error)
        }
    }
}
