package com.blr19c.falowp.bot.plugins.user.database

import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils

/**
 * 用户资料、会话成员和禁用记录共用数据源，建表与业务写入分开提交
 */
internal object UserDatabase {

    private val initialization = Mutex()
    private var initialized = false

    suspend fun <T> transaction(block: suspend JdbcTransaction.() -> T): T {
        initialization.withLock {
            if (!initialized) {
                suspendMultiTransaction {
                    SchemaUtils.create(UserTable, ConversationUserTable, UserBanTable)
                }
                initialized = true
            }
        }
        return suspendMultiTransaction(statement = block)
    }
}
