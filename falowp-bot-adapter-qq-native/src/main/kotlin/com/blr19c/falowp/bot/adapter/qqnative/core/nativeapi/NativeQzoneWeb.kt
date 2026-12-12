package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runInterruptible
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.nio.ByteBuffer
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit

/**
 * 使用当前账号票据访问空间 RPC，写请求不自动重试
 */
internal class NativeQzoneWeb(private val web: ExtensionWeb) {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NEVER).build()

    /**
     * x-oidb 和 x-web-qua 为 QQ 空间要求的自定义请求头
     */
    @Suppress("UastIncorrectHttpHeaderInspection")
    suspend fun call(route: QzoneRoute, body: JsonNode): JsonNode {
        val cookies = web.cookies("qzone.qq.com")
        val gtk = ExtensionWeb.csrf("qzone.qq.com", cookies)
        val request = HttpRequest.newBuilder(
            URI(
                "https://h5.qzone.qq.com/http2rpc/gotrpc/v1/trpc.qzone.${route.service}/${route.method}?g_tk=$gtk"
            )
        ).timeout(Duration.ofSeconds(30))
            .header("Cookie", cookies.entries.joinToString("; ") { [key, value] -> "$key=$value" })
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("Origin", "https://h5.qzone.qq.com")
            .header("Referer", "https://h5.qzone.qq.com/pc-qzone/index.html")
            .header("x-web-qua", "V1_HT5_QZ_9.9.32_001_IDC_B")
            .header(
                "x-oidb",
                mapper.writeValueAsString(obj("uint32_command" to route.command, "uint32_service_type" to route.type))
            )
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build()
        val bytes = send(request, route.write)
        val result = try {
            mapper.readTree(bytes)
        } catch (_: Exception) {
            error(if (route.write) "QQ 空间响应无法解析，操作结果未知" else "QQ 空间响应无法解析")
        }
        return NativeQzoneProtocol.response(result)
    }

    private suspend fun send(request: HttpRequest, write: Boolean): ByteArray = runInterruptible(Dispatchers.IO) {
        val pending = http.sendAsync(request) { LimitedBody() }
        try {
            val response = pending.get(30, TimeUnit.SECONDS)
            check(response.statusCode() == 200) { "HTTP ${response.statusCode()}" }
            response.body()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: InterruptedException) {
            throw interrupted
        } catch (_: Exception) {
            error(if (write) "QQ 空间请求结果未知，请查询后再决定是否重试" else "QQ 空间请求失败")
        } finally {
            pending.cancel(true)
        }
    }

    suspend fun cgi(route: QzoneCgiRoute, parameters: Map<String, String>): JsonNode {
        val cookies = web.cookies("qzone.qq.com")
        val gtk = ExtensionWeb.csrf("qzone.qq.com", cookies)
        val values = parameters.toMutableMap()
        if (route == QzoneCgiRoute.UPLOAD) {
            values["skey"] = cookies["skey"].orEmpty()
            values["p_skey"] = cookies["p_skey"].orEmpty()
            values["url"] = route.url + "?g_tk=$gtk"
        }
        val form = values.entries.joinToString("&") { [key, value] ->
            "${ExtensionWeb.encode(key)}=${ExtensionWeb.encode(value)}"
        }
        val url = route.url + "?g_tk=$gtk" + if (route.write) "" else "&$form"
        val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30))
            .header("Cookie", cookies.entries.joinToString("; ") { [key, value] -> "$key=$value" })
            .header("Origin", "https://user.qzone.qq.com")
            .header("Referer", parameters["qzreferrer"] ?: "https://user.qzone.qq.com/")
        if (route.write) builder.header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form)) else builder.GET()
        val response = send(builder.build(), route.write).toString(Charsets.UTF_8)
        return try {
            NativeQzoneCgiProtocol.parse(response, route == QzoneCgiRoute.DETAIL)
        } catch (error: IllegalStateException) {
            if (route.write) throw IllegalStateException("${error.message}；写入结果未确认，请先查询")
            throw error
        }
    }

    /**
     * 在读取过程中限制响应大小
     */
    private class LimitedBody : HttpResponse.BodySubscriber<ByteArray> {
        private val delegate = HttpResponse.BodySubscribers.ofByteArray()
        private var subscription: Flow.Subscription? = null
        private var size = 0L
        override fun getBody(): CompletionStage<ByteArray> = delegate.body
        override fun onSubscribe(value: Flow.Subscription) {
            subscription = value
            delegate.onSubscribe(value)
        }

        override fun onNext(item: List<ByteBuffer>) {
            size += item.sumOf { it.remaining().toLong() }
            if (size > 8 * 1024 * 1024) {
                subscription?.cancel()
                delegate.onError(IllegalStateException("空间响应过大"))
            } else delegate.onNext(item)
        }

        override fun onError(throwable: Throwable) = delegate.onError(throwable)
        override fun onComplete() = delegate.onComplete()
    }

}

/**
 * 空间 RPC 固定路由
 */
internal enum class QzoneRoute(
    val service: String,
    val method: String,
    val command: String,
    val type: String = "1",
    val write: Boolean = false
) {
    FRIENDS("feeds_reader.FeedsReader", "GetFriendFeeds", "0x97e5", "0"),
    POSTS("feeds_reader.FeedsReader", "GetShuoshuoList", "0x9a97"),
    DETAIL("feeds_reader.FeedsReader", "GetFeedDetail", "0x97b1"),
    COMMENTS("feeds_reader.FeedsReader", "GetComment", "0x9bfd"),
    REPLIES("feeds_reader.FeedsReader", "GetReplies", "0x9bfe"),
    PUBLISH("feeds_writer.FeedsWriter", "PublishFeed", "0x9775", write = true),
    LIKE("interaction_writer.InteractionWriter", "DoLike", "0x9699", write = true),
    UNLIKE("interaction_writer.InteractionWriter", "UnLike", "0x969c", write = true),
    COMMENT("interaction_writer.InteractionWriter", "AddComment", "0x9676", write = true),
    REPLY("interaction_writer.InteractionWriter", "AddReply", "0x9677", write = true)
}
