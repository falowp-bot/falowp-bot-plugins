package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.json.Json
import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.URI
import kotlin.time.Duration.Companion.seconds

/**
 * 官方 Bot API 客户端，独立使用时由调用方关闭
 * 使用 [call] 扩展未封装的方法，令牌仅在发往 Telegram 的请求中使用
 */
class TelegramClient internal constructor(
    private val token: String,
    proxyUrl: String,
    private val endpoint: String
) : Closeable {
    constructor(token: String, proxyUrl: String = "") : this(token, proxyUrl, "https://api.telegram.org")

    init {
        require(token.matches(Regex("[0-9]+:[A-Za-z0-9_-]+"))) { "Telegram 机器人令牌格式无效" }
    }

    private val http = HttpClient(CIO) {
        expectSuccess = false
        followRedirects = false
        engine {
            requestTimeout = 0
            if (proxyUrl.isNotBlank()) {
                val uri = runCatching { URI(proxyUrl) }.getOrNull()
                require(uri?.scheme == "http" && uri.host != null && uri.port in 1..65535) { "TG HTTP 代理地址无效" }
                proxy = ProxyBuilder.http(proxyUrl)
            }
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 75_000
            socketTimeoutMillis = 70_000
        }
    }

    /**
     * 调用 Bot API，返回响应的 result 节点。仅在平台明确拒绝并给出短期限流时间时重试一次
     */
    suspend fun call(
        method: String,
        parameters: Map<String, Any?> = emptyMap(),
        files: Map<String, TelegramUpload> = emptyMap()
    ): JsonNode {
        require(method.matches(METHOD)) { "Telegram 方法名无效" }
        require((parameters.keys + files.keys).all(FIELD::matches) && files.keys.none { it in parameters }) {
            "Telegram 请求字段无效或重复"
        }
        val values = parameters.filterValues { it != null }
        suspend fun request(): JsonNode = guarded(method) {
            http.preparePost("$endpoint/bot$token/$method") {
                if (files.isEmpty()) {
                    contentType(ContentType.Application.Json)
                    setBody(Json.toJsonString(values))
                } else {
                    setBody(multipart(values, files))
                }
            }.execute { response ->
                val code = response.status.value
                val bytes = response.limitedBytes(16 * 1024 * 1024)
                val body = try {
                    Json.readJsonNode(bytes)
                } catch (_: JacksonException) {
                    throw TelegramException(method, code)
                }
                if (!response.status.isSuccess() || !body.path("ok").asBoolean(false)) {
                    val hints = body.path("parameters")
                    throw TelegramException(
                        method, body.path("error_code").asInt(code),
                        hints.get("retry_after")?.asLong(), hints.get("migrate_to_chat_id")?.asLong(),
                        errorReason(body.path("description").asString(""))
                    )
                }
                body.get("result") ?: throw TelegramException(method, code)
            }
        }
        return try {
            request()
        } catch (ex: TelegramException) {
            val seconds = ex.retryAfter ?: throw ex
            if (ex.code != 429 || seconds !in 1L..30L || method == "getUpdates") throw ex
            delay(seconds.seconds)
            request()
        }
    }

    /**
     * multipart 表单中的复合字段按 Bot API 要求编码成 JSON
     */
    private fun multipart(values: Map<String, Any?>, files: Map<String, TelegramUpload>) = MultiPartFormDataContent(
        formData {
            for ([key, value] in values) {
                if (value != null) append(key, value as? String ?: Json.toJsonString(value))
            }
            for ([key, file] in files) {
                append(key, file.bytes, Headers.build {
                    append(HttpHeaders.ContentType, "application/octet-stream")
                    append(HttpHeaders.ContentDisposition, "filename=\"${file.name}\"")
                })
            }
        }
    )

    /**
     * 查询当前机器人
     */
    suspend fun getMe(): TelegramUser = call("getMe").decode()

    /**
     * 拉取未确认的更新，下一次传入已处理的最大 update_id 加一
     */
    suspend fun getUpdates(
        offset: Long? = null, timeout: Int = 30, limit: Int = 100, allowedUpdates: List<String> = emptyList()
    ): List<TelegramUpdate> {
        require(timeout in 0..50 && limit in 1..100)
        val result = call("getUpdates", mapOf(
            "offset" to offset, "timeout" to timeout, "limit" to limit, "allowed_updates" to allowedUpdates
        ))
        check(result.isArray) { "Telegram 更新列表无效" }
        return result.values().map(::TelegramUpdate)
    }

    /**
     * 查询会话信息
     */
    suspend fun getChat(chatId: Long): TelegramChat = call("getChat", mapOf("chat_id" to chatId)).decode()

    /**
     * 查询会话成员及权限
     */
    suspend fun getChatMember(chatId: Long, userId: Long): JsonNode =
        call("getChatMember", mapOf("chat_id" to chatId, "user_id" to userId))

    /**
     * 查询文件元数据
     */
    suspend fun getFile(fileId: String): TelegramFile = call("getFile", mapOf("file_id" to fileId)).decode()

    /**
     * 直接下载文件，不对外提供包含机器人令牌的地址
     */
    suspend fun download(file: TelegramFile): ByteArray {
        val path = requireNotNull(file.path) { "Telegram 文件没有下载路径" }
        require(path.split('/').all { it.matches(FILE_SEGMENT) && it != "." && it != ".." }) { "文件路径无效" }
        require((file.size ?: 0) in 0L..MAX_DOWNLOAD) { "Telegram 文件超过 20 MiB" }
        return guarded("getFile") {
            http.prepareGet("$endpoint/file/bot$token/$path").execute { response ->
                if (!response.status.isSuccess()) throw TelegramException("getFile", response.status.value)
                response.limitedBytes(MAX_DOWNLOAD)
            }
        }
    }

    /**
     * 屏蔽网络异常中可能包含的完整请求地址，保留调用方取消信号
     */
    private suspend fun <T> guarded(method: String, block: suspend () -> T): T = try {
        block()
    } catch (ex: TelegramException) {
        throw ex
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        throw TelegramException(method, 0)
    }

    /**
     * 只保留平台错误类别，避免把令牌、下载地址或用户消息带入日志
     */
    private fun errorReason(description: String): String? {
        val value = description.lowercase()
        return when {
            "chat not found" in value -> "找不到目标会话"
            "blocked by the user" in value -> "用户已屏蔽机器人"
            "not enough rights" in value || "forbidden" in value -> "无权执行该操作"
            "message is too long" in value -> "消息过长"
            "caption is too long" in value -> "媒体说明过长"
            "message is not modified" in value -> "消息内容未变化"
            "file is too big" in value -> "文件过大"
            "file identifier" in value -> "文件标识无效"
            "failed to get http" in value -> "平台无法下载媒体"
            "parse entities" in value -> "文本格式或实体无效"
            "too many requests" in value -> "平台限流"
            "conflict" in value -> "存在其他轮询连接或 Webhook"
            "unauthorized" in value -> "机器人身份验证失败"
            else -> null
        }
    }

    private suspend fun HttpResponse.limitedBytes(max: Int): ByteArray {
        val input = bodyAsChannel()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.readAvailable(buffer)
            if (count < 0) break
            check(output.size() + count <= max) { "Telegram 响应过大" }
            output.write(buffer, 0, count)
        }
        input.closedCause?.let { throw it }
        return output.toByteArray()
    }

    override fun close() {
        http.coroutineContext.cancel()
        http.close()
    }

    private companion object {
        const val MAX_DOWNLOAD = 20 * 1024 * 1024
        val METHOD = Regex("[A-Za-z][A-Za-z0-9]*")
        val FIELD = Regex("[A-Za-z][A-Za-z0-9_]*")
        val FILE_SEGMENT = Regex("[a-zA-Z0-9_.-]+")
    }
}

internal inline fun <reified T> JsonNode.decode(): T = Json.objectMapper().treeToValue(this, T::class.java)
