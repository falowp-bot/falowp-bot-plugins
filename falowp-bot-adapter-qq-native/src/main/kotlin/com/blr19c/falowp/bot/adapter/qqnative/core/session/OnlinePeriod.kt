package com.blr19c.falowp.bot.adapter.qqnative.core.session

import com.blr19c.falowp.bot.system.Log
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * 由持有数据目录独占锁的进程维护，只保留当前账号的连续在线起点
 * 不依赖消息历史开关，重启和重复的上线通知都不会重新计时
 */
internal class OnlinePeriod(root: Path) : Log {
    private val record = root.resolve("online-since")
    private var current = read()

    private fun read(): Pair<String, Long>? {
        return try {
            if (!Files.exists(record)) return null
            val value = Files.readString(record)
            val since = value.substringAfter(':', "").toLongOrNull() ?: return null
            value.substringBefore(':') to since
        } catch (error: IOException) {
            log().warn("QQNative 连续在线记录读取失败", error)
            null
        }
    }

    @Synchronized
    fun online(accountId: String, now: Long = System.currentTimeMillis()): Long {
        current?.let { [account, since] ->
            if (accountId == account && since in 1..now) return since
        }
        current = accountId to now
        try {
            val temp = Files.createTempFile(record.parent, "online-", ".tmp")
            try {
                Files.writeString(temp, "$accountId:$now")
                Files.move(temp, record, ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                Files.deleteIfExists(temp)
            }
        } catch (error: IOException) {
            log().warn("QQNative 连续在线记录保存失败", error)
        }
        return now
    }

    @Synchronized
    fun disconnected() {
        current = null
        try {
            Files.deleteIfExists(record)
        } catch (error: IOException) {
            log().warn("QQNative 连续在线记录清理失败", error)
        }
    }
}
