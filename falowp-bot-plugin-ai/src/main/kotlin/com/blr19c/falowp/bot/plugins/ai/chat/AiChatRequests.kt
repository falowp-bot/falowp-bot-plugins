package com.blr19c.falowp.bot.plugins.ai.chat

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * 有界接纳聊天请求,同一会话串行,不同会话共享并发额度
 * 不创建独立协程,取消和停用仍由框架消息任务负责
 */
internal class AiChatRequests(concurrency: Int = 8, capacity: Int = 72) {
    private class Session {
        val mutex = Mutex()
        var users = 0
    }

    private val admitted = Semaphore(capacity)
    private val running = Semaphore(concurrency)
    private val sessions = mutableMapOf<String, Session>()

    suspend fun run(id: String, onAccepted: () -> Unit = {}, block: suspend () -> Unit): Boolean {
        if (!admitted.tryAcquire()) return false
        val session = synchronized(sessions) {
            sessions.getOrPut(id) { Session() }.also { it.users++ }
        }
        try {
            onAccepted()
            session.mutex.withLock {
                //先等待会话锁,避免同一用户的等待请求占满全部执行额度
                running.withPermit { block() }
            }
            return true
        } finally {
            synchronized(sessions) {
                if (--session.users == 0) sessions.remove(id)
            }
            admitted.release()
        }
    }
}
