package com.blr19c.falowp.bot.plugins.translate

import com.blr19c.falowp.bot.plugins.translate.provider.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

/**
 * 多来源翻译客户端
 * 按来源执行限流、重试和故障切换,独立创建的实例需要手动关闭
 */
class TranslationClient(private val config: TranslateConfig) : Closeable {
    private val http = TranslationHttp(config.requestTimeoutMillis)
    private val states = config.sources.map { SourceState(it, createBackend(it, http)) }
    private val cursor = AtomicInteger()
    private val closed = AtomicBoolean()
    private val lifecycle = SupervisorJob()

    /**
     * 翻译文本
     */
    suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String = "auto",
        sourceId: String? = null
    ): String {
        return translate(TranslationRequest(text, targetLanguage, sourceLanguage, sourceId)).text
    }

    /**
     * 翻译并返回实际来源及调用次数
     */
    suspend fun translate(request: TranslationRequest): TranslationResult = coroutineScope {
        val requestJob = currentCoroutineContext().job
        val registration = lifecycle.invokeOnCompletion { requestJob.cancel() }
        try {
            translateRequest(request)
        } finally {
            registration.dispose()
        }
    }

    /**
     * 校验请求并在总时限内执行翻译
     */
    private suspend fun translateRequest(request: TranslationRequest): TranslationResult {
        check(!closed.get()) { "翻译客户端已关闭" }
        currentCoroutineContext().ensureActive()
        val normalized = request.copy(
            sourceLanguage = normalizeLanguage(request.sourceLanguage),
            targetLanguage = normalizeLanguage(request.targetLanguage)
        )
        require(normalized.targetLanguage != "auto") { "目标语言不能为auto" }
        require(normalized.text.length <= config.maxCharacters) { "翻译文本超过模块长度限制" }
        if (normalized.sourceId != null) require(states.any { it.config.id == normalized.sourceId }) { "指定翻译来源不存在或未启用" }
        if (normalized.text.isBlank() || normalized.sourceLanguage == normalized.targetLanguage) {
            return TranslationResult(
                normalized.text, normalized.sourceLanguage.takeUnless { it == "auto" },
                normalized.targetLanguage, null, null, 0
            )
        }
        val failures = mutableListOf<TranslationFailure>()
        return withTimeoutOrNull(config.totalTimeoutMillis.milliseconds) { route(normalized, failures) }
            ?: throw TranslationException(TranslationFailureKind.TIMEOUT, failures.toList())
    }

    /**
     * 获取来源运行状态
     */
    fun sources(): List<TranslationSourceStatus> = states.map { it.status() }

    /**
     * 按路由顺序调用来源并执行重试
     */
    private suspend fun route(
        request: TranslationRequest,
        failures: MutableList<TranslationFailure>
    ): TranslationResult {
        val bytes = request.text.toByteArray(Charsets.UTF_8).size
        val candidates =
            states.filter { request.sourceId == null || it.config.id == request.sourceId }.filter { source ->
                val kind = source.unsupported(request, bytes)
                if (kind != null) failures.add(TranslationFailure(source.config.id, kind, null))
                kind == null
            }
        if (candidates.isEmpty()) throw TranslationException(TranslationFailureKind.NO_SOURCE, failures.toList())
        val start = if (config.routing == TranslationRouting.ROUND_ROBIN && request.sourceId == null) {
            cursor.getAndUpdate { if (it == Int.MAX_VALUE) 0 else it + 1 } % candidates.size
        } else 0
        val ordered = candidates.drop(start) + candidates.take(start)
        val routes = if (config.failover && request.sourceId == null) ordered else ordered.take(1)
        var attempts = 0
        for (source in routes) {
            for (retry in 0..config.retriesPerSource) {
                currentCoroutineContext().ensureActive()
                if (attempts >= config.maxAttempts) break
                val [_, _, available, lastFailure] = source.status()
                if (!available) {
                    failures.add(
                        TranslationFailure(
                            source.config.id,
                            lastFailure ?: TranslationFailureKind.UNAVAILABLE,
                            "COOLDOWN"
                        )
                    )
                    break
                }
                try {
                    val [text, detectedLanguage] = source.call {
                        attempts++
                        withTimeoutOrNull(config.requestTimeoutMillis.milliseconds) { source.backend.translate(request) }
                            ?: throw ProviderFailure(TranslationFailureKind.TIMEOUT)
                    }
                    source.succeeded()
                    return TranslationResult(
                        text, detectedLanguage ?: request.sourceLanguage.takeUnless { it == "auto" },
                        request.targetLanguage, source.config.id, source.config.provider, attempts
                    )
                } catch (failure: ProviderFailure) {
                    failures.add(TranslationFailure(source.config.id, failure.kind, failure.code))
                    source.failed(failure)
                    if (failure.kind == TranslationFailureKind.INVALID_REQUEST) {
                        throw TranslationException(failure.kind, failures.toList())
                    }
                    if (!failure.retryable || retry == config.retriesPerSource || attempts >= config.maxAttempts) break
                    val backoff = minOf(config.maxDelayMillis, config.baseDelayMillis * (1L shl retry))
                    val delayMillis = maxOf(
                        Random.nextLong(backoff / 2, backoff + 1),
                        failure.retryAfterMillis
                            ?: if (failure.kind == TranslationFailureKind.RATE_LIMIT) config.baseDelayMillis else 0
                    )
                    //等待时间过长时保留来源冷却状态,尝试下一个来源
                    if (delayMillis > config.maxDelayMillis) break
                    delay(delayMillis.milliseconds)
                }
            }
            if (attempts >= config.maxAttempts) break
        }
        throw TranslationException(failures.lastOrNull()?.kind ?: TranslationFailureKind.NO_SOURCE, failures.toList())
    }

    /**
     * 取消执行中的翻译并释放网络资源
     */
    override fun close() {
        if (closed.compareAndSet(false, true)) {
            lifecycle.cancel()
            http.close()
        }
    }

    /**
     * 单个来源的限流与故障状态
     */
    private inner class SourceState(val config: TranslationSourceConfig, val backend: TranslationBackend) {
        private val permits = Semaphore(config.maxConcurrentRequests)
        private val rate = Mutex()
        private var nextRequest: Long? = null
        private val lock = Any()
        private var failures = 0
        private var blockedUntil: Long? = null
        private var authenticationFailed = false
        private var lastFailure: TranslationFailureKind? = null
        private val sourceLanguages = config.sourceLanguages.map(::normalizeLanguage).toSet()
        private val targetLanguages = config.targetLanguages.map(::normalizeLanguage).toSet()

        /**
         * 检查来源的文本和语言限制
         */
        fun unsupported(request: TranslationRequest, bytes: Int): TranslationFailureKind? = when {
            request.text.length > config.maxCharacters || bytes > config.maxUtf8Bytes -> TranslationFailureKind.INVALID_REQUEST
            sourceLanguages.isNotEmpty() && request.sourceLanguage !in sourceLanguages -> TranslationFailureKind.UNSUPPORTED_LANGUAGE
            targetLanguages.isNotEmpty() && request.targetLanguage !in targetLanguages -> TranslationFailureKind.UNSUPPORTED_LANGUAGE
            else -> null
        }

        /**
         * 获取并发许可并等待请求间隔
         */
        suspend fun call(block: suspend () -> BackendResult): BackendResult = permits.withPermit {
            rate.withLock {
                val wait = nextRequest?.let { it - System.nanoTime() } ?: 0
                if (wait > 0) delay(((wait + 999_999) / 1_000_000).milliseconds)
                check(!closed.get()) { "翻译客户端已关闭" }
                val [_, _, available, lastFailure, cooldownMillis] = status()
                if (!available) throw ProviderFailure(
                    lastFailure ?: TranslationFailureKind.UNAVAILABLE,
                    "COOLDOWN",
                    cooldownMillis
                )
                nextRequest = System.nanoTime() + config.minIntervalMillis * 1_000_000
            }
            block()
        }

        /**
         * 获取当前可用状态及剩余冷却时间
         */
        fun status(): TranslationSourceStatus = synchronized(lock) {
            val remaining = blockedUntil?.let { ((it - System.nanoTime()).coerceAtLeast(0) + 999_999) / 1_000_000 } ?: 0
            TranslationSourceStatus(
                config.id, config.provider, !closed.get() && !authenticationFailed && remaining == 0L,
                lastFailure, remaining
            )
        }

        /**
         * 清除已恢复的故障状态
         */
        fun succeeded() = synchronized(lock) {
            failures = 0
            if (!authenticationFailed && (blockedUntil?.let { it - System.nanoTime() <= 0 } != false)) {
                blockedUntil = null
                lastFailure = null
            }
        }

        /**
         * 根据失败类型更新冷却状态
         */
        fun failed(error: ProviderFailure) = synchronized(lock) {
            if (error.code == "COOLDOWN") return@synchronized
            lastFailure = error.kind
            val settings = this@TranslationClient.config
            val cooldown = when (error.kind) {
                TranslationFailureKind.AUTHENTICATION -> {
                    authenticationFailed = true
                    0
                }

                TranslationFailureKind.QUOTA -> settings.quotaCooldownMillis
                TranslationFailureKind.RATE_LIMIT -> error.retryAfterMillis ?: settings.baseDelayMillis
                TranslationFailureKind.NETWORK, TranslationFailureKind.TIMEOUT, TranslationFailureKind.UNAVAILABLE,
                TranslationFailureKind.INVALID_RESPONSE -> {
                    failures++
                    if (failures >= settings.failureThreshold) settings.cooldownMillis else 0
                }

                else -> 0
            }
            if (cooldown > 0) {
                val now = System.nanoTime()
                val remaining = blockedUntil?.let { (it - now).coerceAtLeast(0) } ?: 0
                blockedUntil = now + maxOf(remaining, cooldown * 1_000_000)
            }
        }
    }
}
