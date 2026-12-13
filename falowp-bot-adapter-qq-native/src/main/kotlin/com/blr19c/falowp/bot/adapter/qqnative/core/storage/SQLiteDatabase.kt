package com.blr19c.falowp.bot.adapter.qqnative.core.storage

import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties

/**
 * 通过JDBC访问本地SQLite文件，驱动由运行时提供
 */
internal class SQLiteDatabase(path: Path) {

    private val url = "jdbc:sqlite:${path.toAbsolutePath().normalize().toUri()}"
    private val properties = Properties().apply { setProperty("busy_timeout", "5000") }

    fun connect(): Connection = DriverManager.getConnection(url, properties)
}
