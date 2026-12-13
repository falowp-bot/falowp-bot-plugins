package com.blr19c.falowp.bot.adapter.qqnative.core.session

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.StateRecord
import com.blr19c.falowp.bot.system.Log

/**
 * 由持有数据目录独占锁的进程维护，只保留当前账号的连续在线起点
 * 不依赖消息历史开关，重启和重复的上线通知都不会重新计时
 */
internal class OnlinePeriod(private val record: StateRecord) : Log {
    private var current = read()

    private fun read(): Pair<String, Long>? {
        return try {
            val value = record.read()?.decodeToString() ?: return null
            val since = value.substringAfter(':', "").toLongOrNull() ?: return null
            value.substringBefore(':') to since
        } catch (error: Exception) {
            log().warn("QQNative 连续在线记录读取失败", error)
            null
        }
    }

    @Synchronized
    fun online(accountId: String, now: Long = System.currentTimeMillis()): Long {
        current?.let { [account, since] ->
            if (accountId == account && since in 1..now) return since
        }
        try {
            record.write("$accountId:$now".toByteArray())
            current = accountId to now
        } catch (error: Exception) {
            log().warn("QQNative 连续在线记录保存失败", error)
        }
        return now
    }

    @Synchronized
    fun disconnected() {
        current = null
        try {
            record.delete()
        } catch (error: Exception) {
            log().warn("QQNative 连续在线记录清理失败", error)
        }
    }
}
