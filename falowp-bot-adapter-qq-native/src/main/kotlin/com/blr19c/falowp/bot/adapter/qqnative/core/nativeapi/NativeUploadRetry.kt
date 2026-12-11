package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.system.Log
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 重试同一上传块的网络失败，不重跑消息发送或已经完成的数据块
 */
internal class NativeUploadRetry(
    private val delays: List<Duration> = listOf(1.seconds, 2.seconds, 4.seconds)
) : Log {

    suspend fun <T> execute(offset: Long, upload: suspend () -> T): T {
        var retries = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return upload()
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (retries >= delays.size) throw error
                log().warn("QQNative-上传块重试 偏移={} 重试={}/{}", offset, retries + 1, delays.size)
                delay(delays[retries++])
            }
        }
    }
}
