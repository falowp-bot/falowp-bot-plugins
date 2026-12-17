package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.LongBlobColumnType
import com.blr19c.falowp.bot.plugins.db.multiTransaction
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.upsert

/**
 * 消息原文表，由适配器在启动时创建
 */
@Suppress("ExposedReference")
internal object MessageHistoryTable : Table("qq-native-message") {
    val keyHash = varchar("key_hash", 64)
    val account = varchar("account", 64)
    val message = varchar("message", 64)
    val chatType = integer("chat_type")
    val peer = varchar("peer", 128)
    val savedAt = long("saved_at")
    val payload = registerColumn("payload", LongBlobColumnType())
    override val primaryKey = PrimaryKey(keyHash)

    init {
        index(false, account, message)
    }
}

/**
 * 使用数据库插件管理的事务访问共享数据源
 */
internal class ExposedMessageHistory(
    private val database: String?,
    retentionDays: Int
) : PersistentMessageHistory(retentionDays) {

    init {
        multiTransaction(database) { SchemaUtils.create(MessageHistoryTable) }
    }

    override fun find(account: String, message: String, since: Long): List<HistoryKey> {
        return multiTransaction(database) {
            MessageHistoryTable.select(MessageHistoryTable.chatType, MessageHistoryTable.peer).where {
                (MessageHistoryTable.account eq account) and (MessageHistoryTable.message eq message) and
                        (MessageHistoryTable.savedAt greaterEq since)
            }.map { HistoryKey(account, it[MessageHistoryTable.chatType], it[MessageHistoryTable.peer], message) }
        }
    }

    override fun delete(scope: HistoryScope) {
        multiTransaction(database) {
            MessageHistoryTable.deleteWhere {
                (account eq scope.account) and (chatType eq scope.chatType) and (peer eq scope.peer)
            }
        }
    }

    override fun read(hash: String, since: Long): ByteArray? {
        return multiTransaction(database) {
            MessageHistoryTable.select(MessageHistoryTable.payload).where {
                (MessageHistoryTable.keyHash eq hash) and (MessageHistoryTable.savedAt greaterEq since)
            }.singleOrNull()?.get(MessageHistoryTable.payload)?.bytes
        }
    }

    override fun write(key: HistoryKey, bytes: ByteArray, time: Long, pruneBefore: Long?) {
        multiTransaction(database) {
            MessageHistoryTable.upsert {
                it[keyHash] = key.hash
                it[account] = key.account
                it[message] = key.message
                it[chatType] = key.chatType
                it[peer] = key.peer
                it[savedAt] = time
                it[payload] = ExposedBlob(bytes)
            }
            if (pruneBefore != null) {
                MessageHistoryTable.deleteWhere { savedAt less pruneBefore }
            }
        }
    }
}
