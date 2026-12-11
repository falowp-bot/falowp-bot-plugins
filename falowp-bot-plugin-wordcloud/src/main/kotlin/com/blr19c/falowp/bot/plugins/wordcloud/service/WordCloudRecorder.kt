package com.blr19c.falowp.bot.plugins.wordcloud.service

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 词云消息记录器
 * 使用有界队列和单个消费者批量写入，停用时等待已接收的记录完成
 */
internal class WordCloudRecorder(
    capacity: Int,
    private val append: suspend (List<WordCloudRecord>) -> Unit,
    private val failure: (Throwable) -> Unit
) {

    private sealed interface Command

    private data class Record(val value: WordCloudRecord) : Command

    private data class Flush(val completion: CompletableDeferred<Unit>) : Command

    private val writeFailure = AtomicReference<Throwable?>()
    private val executor = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Command>(capacity, onUndeliveredElement = { command ->
        if (command is Flush) {
            command.completion.completeExceptionally(IllegalStateException("词云记录器已停止"))
        }
    })
    private val worker = executor.launch {
        try {
            consume()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            writeFailure.set(ex)
            failure(ex)
        } finally {
            queue.cancel()
        }
    }

    /**
     * 尝试接收记录，队列已满或停止时返回 false，不阻塞消息处理
     */
    fun offer(record: WordCloudRecord): Boolean {
        return queue.trySend(Record(record)).isSuccess
    }

    /**
     * 等待此前接收的记录保存完成，写入失败时阻止生成不完整的词云
     */
    suspend fun flush() {
        writeFailure.get()?.let { throw it }
        val completion = CompletableDeferred<Unit>()
        withTimeout(15.seconds) {
            queue.send(Flush(completion))
            completion.await()
        }
    }

    /**
     * 停止接收并排空队列，数据库长期不可用时超时报错
     */
    suspend fun close() {
        queue.close()
        try {
            withTimeout(15.seconds) {
                worker.join()
            }
            writeFailure.get()?.let { throw it }
        } finally {
            executor.cancel()
        }
    }

    /**
     * 每批最多保存 100 条记录，首条记录等待不超过 250 毫秒即提交
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun consume() {
        val batch = mutableListOf<WordCloudRecord>()
        var batchStarted = System.nanoTime()
        while (true) {
            val elapsed = (System.nanoTime() - batchStarted) / 1_000_000
            val remaining = if (batch.isEmpty()) 250L else (250L - elapsed).coerceAtLeast(0)
            val result = select {
                queue.onReceiveCatching { it }
                onTimeout(remaining.milliseconds) { null }
            }
            if (result == null) {
                save(batch)
                continue
            }
            if (result.isClosed) {
                save(batch)
                return
            }
            when (val command = result.getOrThrow()) {
                is Record -> {
                    if (batch.isEmpty()) batchStarted = System.nanoTime()
                    batch.add(command.value)
                    if (batch.size >= 100) save(batch)
                }
                is Flush -> {
                    try {
                        save(batch)
                        command.completion.complete(Unit)
                    } catch (ex: Exception) {
                        command.completion.completeExceptionally(ex)
                        throw ex
                    }
                }
            }
        }
    }

    /**
     * 失败后重试两次，仍失败则停止消费者并保留错误状态
     */
    private suspend fun save(batch: MutableList<WordCloudRecord>) {
        if (batch.isEmpty()) return
        val records = batch.toList()
        for (attempt in 0..2) {
            try {
                append(records)
                batch.clear()
                return
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                if (attempt == 2) throw ex
                delay(200.milliseconds * (attempt + 1))
            }
        }
    }
}
