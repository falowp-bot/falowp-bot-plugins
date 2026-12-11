package com.blr19c.falowp.bot.plugins.wordcloud.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * 词云生成调度，限制并发并记录已完成的会话
 */
internal class WordCloudGeneration(private val store: WordCloudStore) {

    private val mutex = Mutex()

    /**
     * 单次只执行一批生成任务，单个会话失败不会影响其他会话
     *
     * @param day 统计日期
     * @param prepare 开始查询前刷新待写入的消息
     * @param send 生成并发送词云，返回 true 后保存发送记录
     * @param failure 记录单个会话的失败原因
     */
    suspend fun run(
        day: LocalDate,
        prepare: suspend () -> Unit,
        send: suspend (WordCloudSession) -> Boolean,
        failure: (WordCloudSession, Exception) -> Unit
    ) {
        if (!mutex.tryLock()) return
        try {
            prepare()
            var cursor = ""
            while (true) {
                currentCoroutineContext().ensureActive()
                val sessions = store.sessions(day, cursor, 100)
                if (sessions.isEmpty()) return
                for (session in sessions) {
                    try {
                        if (store.wasSent(session, day)) continue
                        if (send(session)) store.markSent(session, day)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        failure(session, ex)
                    }
                }
                cursor = sessions.last().key
            }
        } finally {
            mutex.unlock()
        }
    }

    /**
     * 清理与生成互斥，避免正在读取的历史记录被同时删除
     */
    suspend fun cleanup(before: LocalDate) {
        mutex.withLock {
            store.cleanup(before)
        }
    }
}
