package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailureSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tools.jackson.databind.JsonNode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 同一账号串行发送，临时拒绝或失败回执采用有界退避，结果未知时不重发
 */
internal class NativeSendRetry(
    private val accountId: String,
    private val interval: Duration = 500.milliseconds,
    private val retryDelays: List<Duration> = listOf(1.seconds, 2.seconds, 4.seconds),
    private val delivered: (Peer) -> Unit = {}
) : Log {
    private val mutex = Mutex()
    private var lastFinished: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun <T> execute(peer: Peer, send: suspend () -> T): T = mutex.withLock {
        sendWithRetry(peer, send).also { delivered(peer) }
    }

    /**
     * 无独立回执的发送动作只重试明确的临时拒绝，通信异常保留为结果未知
     */
    suspend fun <T> submit(peer: Peer, action: String, send: suspend () -> T): T = execute(peer) {
        try {
            send()
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (error is CancellationException && error !is TimeoutCancellationException) throw error
            if (error is AccountRestricted) throw error
            if (error is NativeSendRejectedException || error is NativeSendFailedException) throw error
            throw NativeSendUnknownException(action, error)
        }
    }

    private suspend fun <T> sendWithRetry(peer: Peer, send: suspend () -> T): T {
        var retries = 0
        while (true) {
            awaitInterval()
            try {
                return send()
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error !is NativeSendFailedException && (error !is NativeSendRejectedException || !error.retryable)) {
                    throw error
                }
                if (retries >= retryDelays.size) throw error
                log().warn(
                    "QQNative-发送退避 账号={} 会话={} 原因={} 重试={}/{} 等待={}ms",
                    accountId, peer.peerUid, error.message, retries + 1, retryDelays.size,
                    retryDelays[retries].inWholeMilliseconds
                )
            } finally {
                lastFinished = TimeSource.Monotonic.markNow()
            }
            delay(retryDelays[retries++])
        }
    }

    private suspend fun awaitInterval() {
        lastFinished?.let { delay(interval - it.elapsedNow()) }
        currentCoroutineContext().ensureActive()
    }
}

internal class NativeSendRejectedException(code: Int, action: String, detail: String) :
    IllegalStateException("NTQQ ${action}失败 ($code)"), CapabilityFailureSource {
    override val failure = CapabilityFailure(Reason.BUSINESS, code.toLong())

    /**
     * 只重试原生服务明确报告的临时故障，权限不足和未知拒绝直接返回
     */
    val retryable = detail.contains("系统繁忙") || detail.contains("服务繁忙") || detail.contains("网络异常")
}

/**
 * 只标记发送提交阶段的拒绝，避免将回执超时当作可重试错误
 */
internal fun checkSendResult(result: JsonNode, action: String = "发送") {
    val code = resultCode(result, action)
    if (code != 0) throw NativeSendRejectedException(code, action, result.s("errMsg"))
}

/**
 * 原生回执明确确认发送失败，可以重新提交
 */
internal class NativeSendFailedException : IllegalStateException("NTQQ 回执确认消息发送失败"), CapabilityFailureSource {
    override val failure = CapabilityFailure(Reason.BUSINESS)
}

/**
 * 已提交但无法确定结果，调用方不能将其当作未发送而直接重发
 */
internal class NativeSendUnknownException(action: String, cause: Throwable) :
    IllegalStateException("$action 结果未知，请核对会话记录，避免重复发送", cause), CapabilityFailureSource {
    override val failure = CapabilityFailure(Reason.UNKNOWN_RESULT)
}
