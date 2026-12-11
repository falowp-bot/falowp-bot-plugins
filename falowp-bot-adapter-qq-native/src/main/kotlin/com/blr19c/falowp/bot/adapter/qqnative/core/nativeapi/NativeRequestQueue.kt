package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * 按登录会话串行处理业务请求，取消和失败只影响当前请求
 */
internal class NativeRequestQueue(scope: CoroutineScope) : AutoCloseable {
    private val requests = Channel<Request<*>>(128, onUndeliveredElement = { it.cancel() })
    private val worker = scope.launch {
        for (request in requests) request.run(this@NativeRequestQueue)
    }.also { job ->
        job.invokeOnCompletion { requests.cancel(CancellationException("QQ 请求队列已关闭")) }
    }

    suspend fun <T> execute(block: suspend () -> T): T {
        val context = currentCoroutineContext()
        context.ensureActive()
        if (context[Execution]?.queue === this) return block()
        val request = Request(context, block)
        try {
            requests.send(request)
            return request.result.await()
        } finally {
            request.cancel()
        }
    }

    override fun close() {
        requests.cancel(CancellationException("QQ 请求队列已关闭"))
        worker.cancel()
    }

    private class Execution(val queue: NativeRequestQueue) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Execution>
    }

    private class Request<T>(private val context: CoroutineContext, private val block: suspend () -> T) {
        val result = CompletableDeferred<T>()

        suspend fun run(queue: NativeRequestQueue) = supervisorScope {
            if (!result.isActive) return@supervisorScope
            val work = async(context.minusKey(Job) + Execution(queue), start = CoroutineStart.LAZY) { block() }
            val cancellation = result.invokeOnCompletion { if (result.isCancelled) work.cancel() }
            try {
                result.complete(work.await())
            } catch (error: Exception) {
                result.completeExceptionally(error)
                currentCoroutineContext().ensureActive()
            } finally {
                cancellation.dispose()
                work.cancel()
                this@Request.cancel()
            }
        }

        fun cancel() {
            result.cancel(CancellationException("QQ 请求已取消"))
        }
    }
}
