package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.SQLiteDatabase
import java.nio.file.Files
import java.nio.file.Path

/**
 * 本地消息原文存储，沿用原有表结构和索引
 */
internal class SQLiteMessageHistory(path: Path, retentionDays: Int) : PersistentMessageHistory(retentionDays) {

    private val database = SQLiteDatabase(path)

    init {
        Files.createDirectories(path.toAbsolutePath().normalize().parent)
        database.connect().use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA journal_mode=WAL")
                statement.executeUpdate(
                    """CREATE TABLE IF NOT EXISTS "qq-native-message" (
                        key_hash VARCHAR(64) NOT NULL PRIMARY KEY,
                        account VARCHAR(64) NOT NULL,
                        message VARCHAR(64) NOT NULL,
                        chat_type INT NOT NULL,
                        peer VARCHAR(128) NOT NULL,
                        saved_at BIGINT NOT NULL,
                        payload BLOB NOT NULL
                    )"""
                )
                statement.executeUpdate(
                    """CREATE INDEX IF NOT EXISTS "qq-native-message_account_message"
                       ON "qq-native-message" (account, message)"""
                )
            }
        }
    }

    override fun find(account: String, message: String, since: Long): List<HistoryKey> {
        return database.connect().use { connection ->
            connection.prepareStatement(
                """SELECT chat_type, peer FROM "qq-native-message" WHERE account = ? AND message = ? AND saved_at >= ?"""
            ).use { statement ->
                statement.setString(1, account)
                statement.setString(2, message)
                statement.setLong(3, since)
                statement.executeQuery().use { rows ->
                    buildList {
                        while (rows.next()) {
                            add(HistoryKey(account, rows.getInt("chat_type"), rows.getString("peer"), message))
                        }
                    }
                }
            }
        }
    }

    override fun delete(scope: HistoryScope) {
        database.connect().use { connection ->
            connection.prepareStatement(
                """DELETE FROM "qq-native-message" WHERE account = ? AND chat_type = ? AND peer = ?"""
            ).use { statement ->
                statement.setString(1, scope.account)
                statement.setInt(2, scope.chatType)
                statement.setString(3, scope.peer)
                statement.executeUpdate()
            }
        }
    }

    override fun read(hash: String, since: Long): ByteArray? {
        return database.connect().use { connection ->
            connection.prepareStatement(
                """SELECT payload FROM "qq-native-message" WHERE key_hash = ? AND saved_at >= ?"""
            ).use { statement ->
                statement.setString(1, hash)
                statement.setLong(2, since)
                statement.executeQuery().use { rows ->
                    if (rows.next()) rows.getBytes("payload") else null
                }
            }
        }
    }

    override fun write(key: HistoryKey, bytes: ByteArray, time: Long, pruneBefore: Long?) {
        database.connect().use { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement(
                    """INSERT INTO "qq-native-message" (key_hash, account, message, chat_type, peer, saved_at, payload)
                       VALUES (?, ?, ?, ?, ?, ?, ?)
                       ON CONFLICT(key_hash) DO UPDATE SET saved_at = excluded.saved_at, payload = excluded.payload"""
                ).use { statement ->
                    statement.setString(1, key.hash)
                    statement.setString(2, key.account)
                    statement.setString(3, key.message)
                    statement.setInt(4, key.chatType)
                    statement.setString(5, key.peer)
                    statement.setLong(6, time)
                    statement.setBytes(7, bytes)
                    statement.executeUpdate()
                }
                if (pruneBefore != null) {
                    connection.prepareStatement("""DELETE FROM "qq-native-message" WHERE saved_at < ?""").use {
                        it.setLong(1, pruneBefore)
                        it.executeUpdate()
                    }
                }
                connection.commit()
            } catch (ex: Exception) {
                connection.rollback()
                throw ex
            }
        }
    }
}
