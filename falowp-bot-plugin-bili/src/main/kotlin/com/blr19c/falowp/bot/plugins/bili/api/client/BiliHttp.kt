package com.blr19c.falowp.bot.plugins.bili.api.client

import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliCookies
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tools.jackson.databind.JsonNode
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds

/**
 * 统一请求、限流和错误处理,只重试幂等读取
 */
internal class BiliHttp(val config: BiliConfig, private val cookies: BiliCookies, engine: HttpClientEngine?) :
    Closeable {
    private val ownedEngine = if (engine == null) CIO.create() else null
    val client = HttpClient(engine ?: requireNotNull(ownedEngine)) {
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) {
            requestTimeoutMillis = config.timeoutMillis
            connectTimeoutMillis = minOf(5000, config.timeoutMillis)
            socketTimeoutMillis = config.timeoutMillis
        }
        install(WebSockets) { maxFrameSize = 16 * 1024 * 1024 }
        defaultRequest { header(HttpHeaders.UserAgent, config.userAgent) }
    }
    private val closed = AtomicBoolean()
    private val lifecycle = SupervisorJob()
    private val rate = Mutex()
    private var nextRequest = 0L

    suspend fun json(
        base: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
        body: Any? = null,
        allowCodes: Set<Int> = emptySet(),
        responseField: String? = "data",
        checkCode: Boolean = true
    ): JsonNode {
        val text = request(base, path, params, form, body)
        return decode(text, allowCodes, responseField, checkCode)
    }

    /**
     * 登录和刷新先校验响应正文,由调用方将令牌与Cookie一起写入
     */
    suspend fun login(
        path: String, params: Map<String, String> = emptyMap(), form: Map<String, String>? = null
    ): Pair<JsonNode, List<Cookie>> = scoped {
        executeRequest(config.passportBase, path, params, form, null) { response ->
            checkStatus(response.status.value)
            decode(readText(response), emptySet(), "data", true) to response.setCookie()
        }
    }

    private fun decode(text: String, allowCodes: Set<Int>, responseField: String?, checkCode: Boolean): JsonNode {
        val result = try {
            Json.readJsonNode(text)
        } catch (_: Exception) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
        if (!checkCode) return responseField?.let(result::path) ?: result
        val code = result.path("code")
        if (!code.isIntegralNumber || !code.canConvertToInt()) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val value = code.asInt()
        if (value != 0 && value !in allowCodes) throw BiliApiException(
            when (value) {
                -101, -111, -1111 -> BiliErrorKind.AUTHENTICATION
                -352, -412 -> BiliErrorKind.RISK_CONTROL
                -509 -> BiliErrorKind.RATE_LIMIT
                -404 -> BiliErrorKind.NOT_FOUND
                in 500..599 -> BiliErrorKind.SERVER
                else -> BiliErrorKind.BUSINESS
            }, value
        )
        return responseField?.let(result::path) ?: result
    }

    suspend fun request(
        base: String, path: String, params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null, body: Any? = null
    ): String = scoped {
        executeRequest(base, path, params, form, body) { response ->
            checkStatus(response.status.value)
            val text = readText(response)
            cookies.save(response.request.url, response.setCookie())
            text
        }
    }

    suspend fun redirect(url: String): String? = scoped {
        executeRequest(url, "", emptyMap(), null, null) { response ->
            if (response.status.value in 300..399) response.headers[HttpHeaders.Location]
            else {
                checkStatus(response.status.value)
                null
            }
        }
    }

    private suspend fun <T> scoped(block: suspend () -> T): T = coroutineScope {
        check(!closed.get()) { "B站客户端已关闭" }
        val requestJob = currentCoroutineContext().job
        val registration = lifecycle.invokeOnCompletion { requestJob.cancel() }
        try {
            block()
        } finally {
            registration.dispose()
        }
    }

    private suspend fun <T> executeRequest(
        base: String,
        path: String,
        params: Map<String, String>,
        form: Map<String, String>?,
        body: Any?,
        receive: suspend (HttpResponse) -> T
    ): T {
        for (attempt in 0..config.retries) {
            currentCoroutineContext().ensureActive()
            try {
                rate.withLock {
                    val wait = nextRequest - System.nanoTime()
                    if (wait > 0) delay(((wait + 999_999) / 1_000_000).milliseconds)
                    nextRequest = System.nanoTime() + config.requestIntervalMillis * 1_000_000
                }
                val url = Url(base.trimEnd('/') + path)
                val cookie = cookies.header(url)
                return withTimeout(config.timeoutMillis.milliseconds) {
                    client.prepareRequest(url) {
                        cookie?.let { header(HttpHeaders.Cookie, it) }
                        method = if (form == null && body == null) HttpMethod.Get else HttpMethod.Post
                        val origin = if (base == config.liveBase) "https://live.bilibili.com" else config.webBase
                        header(HttpHeaders.Referrer, "$origin/")
                        header(HttpHeaders.Origin, origin)
                        params.forEach { [key, value] -> parameter(key, value) }
                        if (form != null) {
                            setBody(FormDataContent(Parameters.build {
                                form.forEach { [key, value] -> append(key, value) }
                            }))
                        }
                        if (body != null) {
                            contentType(ContentType.Application.Json)
                            setBody(Json.toJsonString(body))
                        }
                    }.execute { response -> receive(response) }
                }
            } catch (ex: Exception) {
                currentCoroutineContext().ensureActive()
                val failure = when (ex) {
                    is TimeoutCancellationException, is HttpRequestTimeoutException, is io.ktor.client.network.sockets.ConnectTimeoutException, is io.ktor.client.network.sockets.SocketTimeoutException -> BiliApiException(
                        BiliErrorKind.TIMEOUT
                    )

                    is CancellationException -> throw ex
                    is BiliApiException -> ex
                    is IOException -> BiliApiException(BiliErrorKind.NETWORK)
                    else -> throw ex
                }
                if (form != null || body != null || attempt == config.retries ||
                    failure.kind !in setOf(BiliErrorKind.NETWORK, BiliErrorKind.TIMEOUT, BiliErrorKind.SERVER)
                ) throw failure
                delay((300L * (1L shl attempt)).milliseconds)
            }
        }
        error("请求重试次数无效")
    }

    private fun checkStatus(status: Int) {
        if (status in 200..299) return
        throw BiliApiException(
            when (status) {
                401, 403 -> BiliErrorKind.AUTHENTICATION
                412 -> BiliErrorKind.RISK_CONTROL
                429 -> BiliErrorKind.RATE_LIMIT
                404 -> BiliErrorKind.NOT_FOUND
                in 500..599 -> BiliErrorKind.SERVER
                else -> BiliErrorKind.BUSINESS
            }, status = status
        )
    }

    private suspend fun readText(response: HttpResponse): String {
        val output = ByteArrayOutputStream()
        val input = response.bodyAsChannel()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.readAvailable(buffer)
            if (count < 0) break
            if (output.size() + count > config.maxResponseBytes) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            output.write(buffer, 0, count)
        }
        input.closedCause?.let { throw it }
        return output.toString(Charsets.UTF_8)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            lifecycle.cancel()
            client.coroutineContext.cancel()
            client.close()
            ownedEngine?.close()
        }
    }
}
