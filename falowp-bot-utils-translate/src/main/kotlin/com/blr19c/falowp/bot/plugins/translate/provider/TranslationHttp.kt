package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import tools.jackson.databind.JsonNode
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 基于CIO的翻译请求客户端
 */
internal class TranslationHttp(timeoutMillis: Long) : Closeable {
    private val client = HttpClient(CIO) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = timeoutMillis
            connectTimeoutMillis = minOf(timeoutMillis, 5000)
            socketTimeoutMillis = timeoutMillis
        }
    }

    /**
     * 发送请求并限制响应大小
     */
    suspend fun post(
        endpoint: String,
        body: String,
        contentType: ContentType = ContentType.Application.Json,
        headers: Map<String, String> = emptyMap(),
        parameters: Map<String, String> = emptyMap(),
    ): TranslationResponse {
        try {
            return client.preparePost(endpoint) {
                contentType(contentType)
                headers.forEach { [name, value] -> header(name, value) }
                parameters.forEach { [name, value] -> parameter(name, value) }
                setBody(body)
            }.execute { response ->
                val retryAfter = response.headers[HttpHeaders.RetryAfter]?.let(::retryAfterMillis)
                val output = ByteArrayOutputStream()
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = channel.readAvailable(buffer)
                    if (count < 0) break
                    if (output.size() + count > 2 * 1024 * 1024) throw ProviderFailure(TranslationFailureKind.INVALID_RESPONSE)
                    output.write(buffer, 0, count)
                }
                channel.closedCause?.let { throw it }
                val json = try {
                    Json.readJsonNode(output.toByteArray())
                } catch (_: Exception) {
                    throw ProviderFailure(
                        httpFailure(response.status.value),
                        "HTTP_${response.status.value}",
                        retryAfter
                    )
                }
                TranslationResponse(response.status.value, json, retryAfter)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: ProviderFailure) {
            throw error
        } catch (_: HttpRequestTimeoutException) {
            throw ProviderFailure(TranslationFailureKind.TIMEOUT)
        } catch (_: IOException) {
            throw ProviderFailure(TranslationFailureKind.NETWORK)
        }
    }

    /**
     * 取消请求并释放网络资源
     */
    override fun close() {
        client.coroutineContext.cancel()
        client.close()
    }
}

/**
 * 来源请求失败信息
 */
internal class ProviderFailure(
    val kind: TranslationFailureKind,
    val code: String? = null,
    val retryAfterMillis: Long? = null,
) : RuntimeException("翻译来源请求失败:$kind") {
    val retryable: Boolean
        get() = kind in setOf(
            TranslationFailureKind.NETWORK, TranslationFailureKind.TIMEOUT,
            TranslationFailureKind.RATE_LIMIT, TranslationFailureKind.UNAVAILABLE,
        )
}

/**
 * 来源响应及重试时间
 */
internal class TranslationResponse(val status: Int, val body: JsonNode, val retryAfterMillis: Long?) {
    /**
     * 转换来源错误并过滤异常错误码
     */
    fun fail(kind: TranslationFailureKind, code: String? = null): Nothing {
        //仅保留错误码,避免异常信息包含服务端回显的原文
        val safeCode = code?.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,80}")) }
        throw ProviderFailure(kind, safeCode, retryAfterMillis)
    }

    /**
     * 校验HTTP响应状态
     */
    fun checkStatus() {
        if (status !in 200..299) fail(httpFailure(status), "HTTP_$status")
    }
}

/**
 * 转换HTTP错误类型
 */
internal fun httpFailure(status: Int): TranslationFailureKind = when (status) {
    401, 403 -> TranslationFailureKind.AUTHENTICATION
    408, 504 -> TranslationFailureKind.TIMEOUT
    429 -> TranslationFailureKind.RATE_LIMIT
    in 500..599 -> TranslationFailureKind.UNAVAILABLE
    in 400..499 -> TranslationFailureKind.INVALID_REQUEST
    else -> TranslationFailureKind.INVALID_RESPONSE
}

/**
 * 读取非空翻译结果
 */
internal fun JsonNode.requiredText(): String {
    if (!isString || asString().isBlank()) throw ProviderFailure(TranslationFailureKind.INVALID_RESPONSE)
    return asString()
}

/**
 * 解析Retry-After秒数或日期,最多等待七天
 */
internal fun retryAfterMillis(value: String): Long? {
    value.trim().toLongOrNull()?.let { return it.coerceIn(0, 604_800) * 1000 }
    return try {
        (ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            .toEpochMilli() - System.currentTimeMillis())
            .coerceIn(0, 604_800_000)
    } catch (_: Exception) {
        null
    }
}
