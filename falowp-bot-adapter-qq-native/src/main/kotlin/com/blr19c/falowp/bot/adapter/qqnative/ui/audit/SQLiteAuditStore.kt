package com.blr19c.falowp.bot.adapter.qqnative.ui.audit

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.SQLiteDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection

/**
 * 本地管理台审计，沿用原有SQLite表结构
 */
internal class SQLiteAuditStore(path: Path) : AuditStore {
    private val database = SQLiteDatabase(path)

    init {
        Files.createDirectories(path.parent)
        if (Files.notExists(path)) {
            Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        }
        database.connect().use { connection ->
            connection.createStatement().use {
                it.executeUpdate(
                    """CREATE TABLE IF NOT EXISTS events (
                        id INTEGER PRIMARY KEY, time INTEGER, actor TEXT, device TEXT, address TEXT,
                        action TEXT, detail TEXT, status INTEGER)"""
                )
            }
        }
    }

    private fun prune(connection: Connection) {
        connection.prepareStatement(
            "DELETE FROM events WHERE time < ? OR id IN (SELECT id FROM events ORDER BY id DESC LIMIT -1 OFFSET ?)"
        ).use {
            it.setLong(1, AuditStore.cutoff())
            it.setInt(2, AuditStore.LIMIT)
            it.executeUpdate()
        }
    }

    override fun append(record: AuditRecord) {
        database.connect().use { connection ->
            connection.prepareStatement(
                "INSERT INTO events(time,actor,device,address,action,detail,status) VALUES(?,?,?,?,?,?,?)"
            ).use {
                it.setLong(1, record.time)
                it.setString(2, record.actor)
                it.setString(3, record.device)
                it.setString(4, record.address)
                it.setString(5, record.action)
                it.setString(6, record.detail)
                it.setInt(7, record.status)
                it.executeUpdate()
            }
            prune(connection)
        }
    }

    override fun list(): List<AuditRecord> = database.connect().use { connection ->
        prune(connection)
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT * FROM events ORDER BY id DESC LIMIT ${AuditStore.LIMIT}").use { rows ->
                buildList {
                    while (rows.next()) {
                        add(
                            AuditRecord(
                                rows.getLong("time"), rows.getString("actor"), rows.getString("device"),
                                rows.getString("address"), rows.getString("action"), rows.getString("detail"),
                                rows.getInt("status"), rows.getLong("id")
                            )
                        )
                    }
                }
            }
        }
    }
}
