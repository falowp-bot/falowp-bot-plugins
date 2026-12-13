package com.blr19c.falowp.bot.plugins.bili.api.auth.database

import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliSession
import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliSessionStore
import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.*

/**
 * 使用db包持久化会话,sessionId隔离账号,databaseName未指定时使用主数据源
 * 首次读写时建表,数据库异常直接传播,不回退到内存或覆盖损坏数据
 */
class DatabaseBiliSessionStore(
    internal val sessionId: String = "default", internal val databaseName: String? = null
) : BiliSessionStore {
    private val initialization = Mutex()
    private var initialized = false

    init {
        require(sessionId.isNotBlank() && sessionId.length <= 128)
    }

    private suspend fun initialize() = initialization.withLock {
        if (initialized) return@withLock
        suspendMultiTransaction(databaseName) { SchemaUtils.create(BiliSessionTable) }
        try {
            suspendMultiTransaction(databaseName) {
                if (BiliSessionTable.selectAll().where { BiliSessionTable.id eq sessionId }.empty()) {
                    BiliSessionTable.insert {
                        it[id] = sessionId
                        it[payload] = Json.toJsonString(BiliSession())
                        it[revision] = 0
                    }
                }
            }
        } catch (ex: ExposedSQLException) {
            //并发初始化只接受已经成功创建的同一会话,不吞掉其他数据库错误
            if (ex.sqlState !in setOf("23505", "23000")) throw ex
            val exists = suspendMultiTransaction(databaseName) {
                !BiliSessionTable.selectAll().where { BiliSessionTable.id eq sessionId }.empty()
            }
            if (!exists) throw ex
        }
        initialized = true
    }

    override suspend fun load(): BiliSession {
        initialize()
        return suspendMultiTransaction(databaseName) {
            val row = BiliSessionTable.selectAll().where { BiliSessionTable.id eq sessionId }.single()
            Json.readObj<BiliSession>(row[BiliSessionTable.payload])
        }
    }

    override suspend fun update(transform: (BiliSession) -> BiliSession): BiliSession {
        initialize()
        return suspendMultiTransaction(databaseName) {
            val row = BiliSessionTable.selectAll().where { BiliSessionTable.id eq sessionId }.forUpdate().single()
            val updated = transform(Json.readObj(row[BiliSessionTable.payload]))
            val version = row[BiliSessionTable.revision]
            val count =
                BiliSessionTable.update({ (BiliSessionTable.id eq sessionId) and (BiliSessionTable.revision eq version) }) {
                    it[payload] = Json.toJsonString(updated)
                    it[revision] = version + 1
                }
            check(count == 1) { "B站会话已被其他事务修改" }
            updated
        }
    }
}

/**
 * 一个账号会话整体提交,保留Cookie与刷新令牌的关联
 */
internal object BiliSessionTable : Table("bili_api_session") {
    val id = varchar("session_id", 128)
    val payload = text("payload")
    val revision = long("revision")
    override val primaryKey = PrimaryKey(id)
}
