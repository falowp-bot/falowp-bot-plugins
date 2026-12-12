package com.blr19c.falowp.bot.plugins.s3

import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactive.asPublisher
import org.reactivestreams.Publisher
import org.reactivestreams.Subscriber
import org.reactivestreams.Subscription
import software.amazon.awssdk.http.SdkHttpConfigurationOption
import software.amazon.awssdk.http.SdkHttpResponse
import software.amazon.awssdk.http.async.AsyncExecuteRequest
import software.amazon.awssdk.http.async.SdkAsyncHttpClient
import software.amazon.awssdk.http.async.SdkHttpContentPublisher
import software.amazon.awssdk.utils.AttributeMap
import java.io.EOFException
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 将AWS异步HTTP请求交给CIO执行，签名、重试及分片仍由AWS SDK管理。
 *
 * 独立客户端不安装序列化、解压、重试和重定向插件，避免修改已签名的请求或重复上传。
 * 仅用于HTTP/1.1请求，不支持事件流等全双工协议。
 */
class KtorCioAsyncHttpClient private constructor(defaults: AttributeMap) : SdkAsyncHttpClient {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val closed = AtomicBoolean()
    private val client = HttpClient(CIO) {
        expectSuccess = false
        followRedirects = false
        useDefaultTransformers = false
        engine {
            requestTimeout = 0
            maxConnectionsCount = defaults[SdkHttpConfigurationOption.MAX_CONNECTIONS] ?: 50
        }
        install(HttpTimeout) {
            // 整次调用的期限由AWS SDK控制，网络停滞仍受连接和读超时限制。
            connectTimeoutMillis = defaults[SdkHttpConfigurationOption.CONNECTION_TIMEOUT]?.toMillis() ?: 10_000
            socketTimeoutMillis = defaults[SdkHttpConfigurationOption.READ_TIMEOUT]?.toMillis() ?: 30_000
        }
    }

    override fun clientName(): String = "KtorCioAsync"

    override fun execute(request: AsyncExecuteRequest): CompletableFuture<Void> {
        val result = CompletableFuture<Void>()
        val job = scope.async(start = CoroutineStart.LAZY) {
            check(!closed.get()) { "CIO HTTP客户端已关闭" }
            require(!request.fullDuplex()) { "CIO HTTP客户端不支持全双工请求" }
            val http = request.request()
            client.prepareRequest {
                // 使用AWS生成的编码URL，不能按解码后的路径或参数重新构造。
                url(http.getUri().toASCIIString())
                method = HttpMethod.parse(http.method().name)
                http.headers().forEach { [name, values] -> headers.appendAll(name, values) }
                request.requestContentPublisher()?.let { body ->
                    setBody(
                        RequestBody(
                            body,
                            http.firstMatchingHeader(HttpHeaders.ContentLength).orElse(null)?.toLong()
                        )
                    )
                }
            }.execute { response ->
                val handler = request.responseHandler()
                handler.onHeaders(
                    SdkHttpResponse.builder()
                        .statusCode(response.status.value)
                        .statusText(response.status.description)
                        .headers(response.headers.entries().associate { [key, value] -> key to value })
                        .build()
                )
                val length = if (http.method().name == "HEAD" || response.status.value in setOf(204, 304)) null
                else response.headers[HttpHeaders.ContentLength]?.toLong()
                val body = ResponseBody(response.bodyAsChannel(), length)
                try {
                    handler.onStream(body)
                    // 必须等订阅者消费完成，才能释放CIO响应和完成AWS请求。
                    body.completion.await()
                } finally {
                    body.close()
                }
            }
        }
        result.whenComplete { _, _ -> if (result.isCancelled) job.cancel() }
        job.invokeOnCompletion { error ->
            if (error == null) {
                result.complete(null)
            } else {
                try {
                    request.responseHandler().onError(error)
                } catch (callbackError: Throwable) {
                    if (callbackError !== error) error.addSuppressed(callbackError)
                } finally {
                    result.completeExceptionally(error)
                }
            }
        }
        job.start()
        return result
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        scope.cancel("CIO HTTP客户端已关闭")
        client.close()
    }

    class Builder : SdkAsyncHttpClient.Builder<Builder> {
        override fun buildWithDefaults(serviceDefaults: AttributeMap): KtorCioAsyncHttpClient =
            KtorCioAsyncHttpClient(serviceDefaults)
    }

    companion object {
        fun builder(): Builder = Builder()
    }

    /**
     * 每次只向AWS请求一个数据块，写入CIO时继续按固定大小分段，避免整文件缓冲。
     */
    private class RequestBody(
        private val publisher: SdkHttpContentPublisher,
        headerLength: Long?,
    ) : OutgoingContent.WriteChannelContent() {
        override val contentLength: Long? = headerLength ?: publisher.contentLength().orElse(null)

        override suspend fun writeTo(channel: ByteWriteChannel) {
            val bytes = ByteArray(64 * 1024)
            publisher.asFlow().buffer(0).collect { buffer ->
                val data = buffer.duplicate()
                while (data.hasRemaining()) {
                    val count = minOf(data.remaining(), bytes.size)
                    data.get(bytes, 0, count)
                    channel.writeFully(bytes, 0, count)
                }
                channel.flush()
            }
        }
    }

    /**
     * CIO响应只允许消费一次。官方Flow桥接负责背压，订阅取消同时结束HTTP请求。
     */
    private class ResponseBody(
        private val channel: ByteReadChannel,
        private val contentLength: Long?,
    ) : Publisher<ByteBuffer> {
        val completion = CompletableDeferred<Unit>()
        private val subscribed = AtomicBoolean()
        private val subscription = AtomicReference<Subscription?>()
        private val closed = AtomicBoolean()

        override fun subscribe(subscriber: Subscriber<in ByteBuffer>) {
            if (!subscribed.compareAndSet(false, true)) {
                subscriber.onSubscribe(object : Subscription {
                    override fun request(n: Long) = Unit
                    override fun cancel() = Unit
                })
                subscriber.onError(IllegalStateException("HTTP响应流只能订阅一次"))
                return
            }
            flow {
                var received = 0L
                while (true) {
                    val bytes = ByteArray(64 * 1024)
                    val count = channel.readAvailable(bytes)
                    if (count < 0) break
                    if (count > 0) {
                        received += count
                        emit(ByteBuffer.wrap(bytes, 0, count))
                    }
                }
                channel.closedCause?.let { throw it }
                if (contentLength != null && received != contentLength) {
                    throw EOFException("HTTP响应长度不匹配: expected=$contentLength, received=$received")
                }
            }.asPublisher(Dispatchers.IO).subscribe(object : Subscriber<ByteBuffer> {
                override fun onSubscribe(upstream: Subscription) {
                    subscription.set(upstream)
                    if (closed.get()) upstream.cancel()
                    subscriber.onSubscribe(object : Subscription {
                        override fun request(n: Long) = upstream.request(n)
                        override fun cancel() {
                            upstream.cancel()
                            completion.cancel(CancellationException("HTTP响应订阅已取消"))
                        }
                    })
                }

                override fun onNext(value: ByteBuffer) = subscriber.onNext(value)

                override fun onError(error: Throwable) {
                    try {
                        subscriber.onError(error)
                    } finally {
                        completion.completeExceptionally(error)
                    }
                }

                override fun onComplete() {
                    try {
                        subscriber.onComplete()
                        completion.complete(Unit)
                    } catch (error: Throwable) {
                        completion.completeExceptionally(error)
                    }
                }
            })
        }

        fun close() {
            closed.set(true)
            subscription.get()?.cancel()
            channel.cancel(null)
        }
    }
}
