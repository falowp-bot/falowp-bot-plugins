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
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.time.Duration.Companion.milliseconds

/**
 * 统一请求、限流和错误处理,只重试幂等读取和分片传输
 */
internal class BiliHttp(val config: BiliConfig, private val cookies: BiliCookies, engine: HttpClientEngine?) :
    Closeable {
    private val pictureHost = Regex("i[0-9]+[.]hdslb[.]com")
    private val pictureTypes = setOf("jpeg", "jpg", "png", "webp", "gif", "avif")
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
        checkCode: Boolean = true,
        cookieHeader: String? = null
    ): JsonNode {
        val text = request(base, path, params, form, body, cookieHeader)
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
        result.checkBusinessCode(allowCodes)
        return responseField?.let(result::path) ?: result
    }

    suspend fun request(
        base: String, path: String, params: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null, body: Any? = null, cookieHeader: String? = null
    ): String = scoped {
        executeRequest(base, path, params, form, body, cookieHeader) { response ->
            checkStatus(response.status.value)
            val text = readText(response)
            cookies.save(response.request.url, response.setCookie())
            text
        }
    }

    /**
     * 仅从图片 CDN 获取卡片配图，保留签名参数，不附带登录凭证或跟随重定向
     */
    suspend fun picture(address: String): ByteArray = scoped {
        val url = Url(if (address.startsWith("//")) "https:$address" else address)
        require(url.protocol in setOf(URLProtocol.HTTPS, URLProtocol.HTTP) && url.port == url.protocol.defaultPort)
        require(url.user == null && url.password == null && url.host.matches(pictureHost))
        send(retry = false) {
            client.prepareGet("https://${url.host}${url.encodedPathAndQuery}") {
                timeout { requestTimeoutMillis = minOf(config.timeoutMillis, 5000L) }
            }.execute { response ->
                checkStatus(response.status.value)
                val type = response.contentType()
                require(type?.contentType == "image" && type.contentSubtype in pictureTypes)
                readBytes(response)
            }
        }
    }

    /**
     * 字幕地址来自播放器,仅允许字幕CDN,原样保留签名参数且不发送登录凭证
     */
    suspend fun subtitle(address: String): JsonNode = scoped {
        val url = Url(if (address.startsWith("//")) "https:$address" else address)
        require(url.protocol == URLProtocol.HTTPS && url.port == 443 && url.user == null && url.password == null)
        require(url.host in setOf("i0.hdslb.com", "i1.hdslb.com", "i2.hdslb.com", "aisubtitle.hdslb.com", "subtitle.bilibili.com"))
        require(url.encodedPath.startsWith("/bfs/subtitle/"))
        send(retry = true) {
            client.prepareGet(url).execute { response ->
                checkStatus(response.status.value)
                val text = readText(response)
                try {
                    Json.readJsonNode(text)
                } catch (_: Exception) {
                    throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
                }
            }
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
        cookieHeader: String? = null,
        receive: suspend (HttpResponse) -> T
    ): T = send(retry = form == null && body == null) {
        val url = Url(base.trimEnd('/') + path)
        val cookie = cookieHeader ?: cookies.header(url)
        withTimeout(config.timeoutMillis.milliseconds) {
            client.prepareRequest(url) {
                cookie?.let { header(HttpHeaders.Cookie, it) }
                method = if (form == null && body == null) HttpMethod.Get else HttpMethod.Post
                val origin = when (base) {
                    config.liveBase -> "https://live.bilibili.com"
                    config.memberBase -> config.memberBase
                    else -> config.webBase
                }
                header(HttpHeaders.Referrer, "$origin/")
                header(HttpHeaders.Origin, origin)
                params.forEach { [key, value] -> parameter(key, value) }
                if (form != null) {
                    setBody(FormDataContent(Parameters.build {
                        form.forEach { [key, value] -> append(key, value) }
                    }))
                }
                if (body is MultiPartFormDataContent) setBody(body)
                else if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(Json.toJsonString(body))
                }
            }.execute { response -> receive(response) }
        }
    }

    /**
     * 上传节点只使用单独的上传凭证,不读写登录Cookie,仅允许重传同一分片
     */
    suspend fun upload(
        url: Url, auth: String, params: Map<String, String>, chunk: ByteArray? = null, body: Any? = null
    ): Pair<String, String?> = scoped {
        send(retry = chunk != null) {
            withTimeout(config.uploadTimeoutMillis.milliseconds) {
                client.prepareRequest(url) {
                    method = if (chunk == null) HttpMethod.Post else HttpMethod.Put
                    timeout {
                        requestTimeoutMillis = config.uploadTimeoutMillis
                        socketTimeoutMillis = config.uploadTimeoutMillis
                    }
                    header("X-Upos-Auth", auth)
                    header(HttpHeaders.Referrer, "${config.memberBase}/")
                    header(HttpHeaders.Origin, config.memberBase)
                    params.forEach { [key, value] -> parameter(key, value) }
                    if (chunk != null) {
                        contentType(ContentType.Application.OctetStream)
                        setBody(chunk)
                    } else if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(Json.toJsonString(body))
                    }
                }.execute { response ->
                    checkStatus(response.status.value)
                    readText(response) to response.headers[HttpHeaders.ETag]
                }
            }
        }
    }

    /**
     * 探测上传节点的响应延迟,不使用账号Cookie或上传凭证
     */
    suspend fun probe(url: Url): Long = scoped {
        send(retry = false) {
            val limit = minOf(config.timeoutMillis, 3000L)
            withTimeout(limit.milliseconds) {
                val start = System.nanoTime()
                client.prepareGet(url) {
                    timeout { requestTimeoutMillis = limit }
                    header(HttpHeaders.Referrer, "${config.memberBase}/")
                }.execute { response ->
                    checkStatus(response.status.value)
                    if (readText(response).trim() !in setOf("OK", "HCSGW_OK")) {
                        throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
                    }
                }
                (System.nanoTime() - start) / 1_000_000
            }
        }
    }

    private suspend fun <T> send(retry: Boolean, block: suspend () -> T): T {
        for (attempt in 0..config.retries) {
            currentCoroutineContext().ensureActive()
            try {
                rate.withLock {
                    val wait = nextRequest - System.nanoTime()
                    if (wait > 0) delay(((wait + 999_999) / 1_000_000).milliseconds)
                    nextRequest = System.nanoTime() + config.requestIntervalMillis * 1_000_000
                }
                return block()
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
                if (!retry || attempt == config.retries ||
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
                401 -> BiliErrorKind.AUTHENTICATION
                403 -> BiliErrorKind.FORBIDDEN
                412 -> BiliErrorKind.RISK_CONTROL
                429 -> BiliErrorKind.RATE_LIMIT
                404 -> BiliErrorKind.NOT_FOUND
                in 500..599 -> BiliErrorKind.SERVER
                else -> BiliErrorKind.BUSINESS
            }, status = status
        )
    }

    private suspend fun readText(response: HttpResponse): String {
        val bytes = readBytes(response)
        val encoding = response.headers[HttpHeaders.ContentEncoding]?.lowercase()
        if (encoding == null || encoding == "identity") return bytes.decodeToString()
        return withContext(Dispatchers.Default) { decompress(bytes, encoding) }
    }

    //弹幕接口使用不带zlib头的deflate,解压后同样限制响应大小
    private fun decompress(bytes: ByteArray, encoding: String): String {
        val inflater = if (encoding == "deflate") Inflater(true) else null
        try {
            val input = when (encoding) {
                "deflate" -> InflaterInputStream(bytes.inputStream(), inflater)
                "gzip" -> GZIPInputStream(bytes.inputStream())
                else -> throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            }
            val decoded = input.use { it.readNBytes(config.maxResponseBytes + 1) }
            if (decoded.size > config.maxResponseBytes) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            return decoded.decodeToString()
        } catch (_: IOException) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        } finally {
            inflater?.end()
        }
    }

    private suspend fun readBytes(response: HttpResponse): ByteArray {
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
        return output.toByteArray()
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
