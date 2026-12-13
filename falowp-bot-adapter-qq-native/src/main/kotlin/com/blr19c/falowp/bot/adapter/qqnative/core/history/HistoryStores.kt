package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.system.adapterConfigProperty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class HistorySettings(
    val enabled: Boolean = true,
    val backend: String = "auto",
    val database: String = "",
    val sqlitePath: String = "messages.sqlite",
    val retentionDays: Int = 30
) {
    init {
        require(backend in setOf("auto", "db", "sqlite", "memory"))
        require(retentionDays > 0)
    }

    companion object {
        fun configured(): HistorySettings {
            fun value(name: String, default: String) = adapterConfigProperty("qqNative.history.$name") { default }
            return HistorySettings(
                value("enabled", "true").toBooleanStrict(), value("backend", "auto"),
                value("database", ""), value("sqlitePath", "messages.sqlite"), value("retentionDays", "30").toInt()
            )
        }
    }
}

/**
 * 共享数据库直接提交事务，本地SQLite通过补偿日志恢复未完成的写入
 */
internal object HistoryStores {
    suspend fun open(storage: NativeStorage): MessageHistory = withContext(Dispatchers.IO) {
        if (!storage.persistHistory) return@withContext MemoryMessageHistory()
        val days = storage.settings.retentionDays
        if (storage.shared) return@withContext ExposedMessageHistory(storage.database, days)
        val history = SQLiteMessageHistory(storage.root.resolve(storage.settings.sqlitePath), days)
        JournalMessageHistory(history, storage.root.resolve("history-pending"), days).also { it.replay() }
    }

    fun inbox(storage: NativeStorage, account: String): NativeEventInbox {
        if (!storage.persistHistory) return FileEventInbox()
        if (storage.shared) return ExposedEventInbox(storage, account)
        val directory = storage.root.resolve("event-inbox").resolve(HistoryKey(account, 0, "", "").hash)
        return FileEventInbox(directory)
    }
}
