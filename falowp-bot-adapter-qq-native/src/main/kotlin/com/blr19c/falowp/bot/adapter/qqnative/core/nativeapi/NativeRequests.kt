package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailureSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import tools.jackson.databind.JsonNode
import java.io.IOException
import java.util.UUID
import kotlin.time.TimeSource

/**
 * 单个 QQ 会话的业务请求记录。仅保留固定的服务名、方法名、计数和耗时
 * 登录和连接监测使用独立的桥接实例，账号受限时仍可接收连接状态
 */
internal class NativeRequests {
    private val counters = linkedMapOf<String, Counter>()

    @Volatile
    var restriction: String? = null
        private set

    /**
     * 不检查聊天内容。只使用原生错误回执中明确的账号限制提示
     */
    suspend fun execute(service: String, method: String, call: suspend () -> JsonNode): JsonNode {
        val started = TimeSource.Monotonic.markNow()
        var failure: String? = null
        try {
            if (restriction != null) throw AccountRestricted()
            val response = call()
            val code = response.s("errCode").toIntOrNull() ?: response.s("result").toIntOrNull()
            if (code != null && code != 0) {
                failure = code.toString()
                if (restricted(response.s("errMsg")) || restricted(response.s("errorMsg"))) {
                    restrictAccount()
                    throw AccountRestricted(code)
                }
            }
            return response
        } catch (error: Exception) {
            failure = failure ?: when (error) {
                is AccountRestricted -> "blocked"
                is TimeoutCancellationException -> "timeout"
                is SendReceiptReceived -> if (error.successful) null else "send_failed"
                is CancellationException -> "cancelled"
                is IOException -> "network"
                else -> "error"
            }
            throw error
        } finally {
            record("$service.$method", started.elapsedNow().inWholeMilliseconds, failure)
        }
    }

    private fun restricted(message: String): Boolean = message.contains("身份认证已失效") ||
            message.contains("账号已被限制") || message.contains("账号被限制") ||
            message.contains("帐号已被限制") || message.contains("账号已被冻结")

    @Synchronized
    private fun restrictAccount() {
        if (restriction == null) restriction = UUID.randomUUID().toString()
    }

    /**
     * 所有者在官方客户端完成验证后手动恢复。旧页面不能解除后续限制
     */
    @Synchronized
    fun resume(revision: String) {
        require(restriction == revision) { "账号状态已变化" }
        restriction = null
    }

    @Synchronized
    private fun record(action: String, elapsed: Long, failure: String?) {
        val counter = counters.getOrPut(action) { Counter() }
        when (failure) {
            "blocked" -> counter.blocked++
            "cancelled" -> counter.cancelled++
            else -> {
                counter.calls++
                counter.duration += elapsed
                counter.lastCall = System.currentTimeMillis()
                if (failure != null) {
                    counter.failed++
                    counter.lastError = failure
                    counter.lastFailure = counter.lastCall
                }
            }
        }
    }

    @Synchronized
    fun snapshot(): Map<String, Counter> = counters.mapValues { it.value.copy() }

    /**
     * 耗时按毫秒累计，失败率只统计实际发出的请求
     */
    data class Counter(
        var calls: Long = 0,
        var failed: Long = 0,
        var blocked: Long = 0,
        var cancelled: Long = 0,
        var duration: Long = 0,
        var lastCall: Long? = null,
        var lastError: String? = null,
        var lastFailure: Long? = null
    )
}

/**
 * 明确受限后终止业务操作，禁止退避重试
 */
internal class AccountRestricted(code: Int? = null) :
    IllegalStateException("QQ 账号受限，请在官方客户端完成验证"), CapabilityFailureSource {
    override val failure = CapabilityFailure(Reason.RISK_CONTROL, code?.toLong())
}

/**
 * 已从消息回执获知结果，只取消对提交响应的等待，诊断按实际发送结果计数
 */
internal class SendReceiptReceived(val successful: Boolean) : CancellationException("已收到发送回执")
