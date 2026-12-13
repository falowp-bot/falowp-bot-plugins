package com.blr19c.falowp.bot.adapter.qqnative.core.storage

import com.blr19c.falowp.bot.adapter.qqnative.core.history.HistorySettings
import com.blr19c.falowp.bot.adapter.qqnative.core.transport.qqDataDirectory
import com.blr19c.falowp.bot.system.adapterConfigProperty
import java.nio.file.Path

/**
 * 启动时统一选择存储位置，已选用的数据源发生故障时禁止回退到本地
 */
internal class NativeStorage(
    val settings: HistorySettings,
    val root: Path,
    val instance: String = "default"
) {
    val database = settings.database.ifBlank { null }
    val shared = when (settings.backend) {
        "sqlite" -> false
        "db" -> {
            check(hasDatabase()) { "history.backend=db 需要引入 falowp-bot-utils-db" }
            true
        }
        else -> hasDatabase()
    }
    private val state by lazy { ExposedStateStore(database) }
    val persistHistory = settings.enabled && settings.backend != "memory"

    init {
        require(!shared || instance.matches(Regex("[a-zA-Z0-9_.-]{1,64}"))) { "无效的 qqNative.storageId" }
    }

    fun record(name: String, path: Path = root.resolve(name)): StateRecord {
        return if (shared) state.record("$instance:$name") else FileStateRecord(path)
    }

    companion object {
        val current by lazy {
            NativeStorage(
                HistorySettings.configured(), qqDataDirectory(),
                adapterConfigProperty("qqNative.storageId") { "default" }
            )
        }

        private fun hasDatabase(): Boolean {
            return try {
                Class.forName("com.blr19c.falowp.bot.plugins.db.Database", false, NativeStorage::class.java.classLoader)
                true
            } catch (_: ClassNotFoundException) {
                false
            }
        }
    }
}
