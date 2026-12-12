package com.blr19c.falowp.bot.plugins.bili.api.auth

/**
 * 会话持久化接口,update必须在存储事务中原子执行,转换函数不得执行外部操作
 */
interface BiliSessionStore {
    suspend fun load(): BiliSession
    suspend fun update(transform: (BiliSession) -> BiliSession): BiliSession
    suspend fun save(session: BiliSession) {
        update { session }
    }
}
