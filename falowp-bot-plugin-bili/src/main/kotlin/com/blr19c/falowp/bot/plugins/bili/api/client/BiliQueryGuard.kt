package com.blr19c.falowp.bot.plugins.bili.api.client

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * 按客户端和查询接口串行请求。平台要求验证时短暂暂停该接口，排队中的请求不会继续访问平台
 */
internal class BiliQueryGuard {
    private val mutex = Mutex()
    private var resumeAt: TimeMark? = null

    suspend fun <T> query(block: suspend () -> T): T = mutex.withLock {
        if (resumeAt?.hasNotPassedNow() == true) throw BiliApiException(BiliErrorKind.RISK_CONTROL)
        try {
            block()
        } catch (ex: BiliApiException) {
            if (ex.kind == BiliErrorKind.RISK_CONTROL) resumeAt = TimeSource.Monotonic.markNow() + 1.minutes
            throw ex
        }
    }
}
