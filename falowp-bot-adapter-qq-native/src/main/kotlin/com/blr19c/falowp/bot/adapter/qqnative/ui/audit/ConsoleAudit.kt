package com.blr19c.falowp.bot.adapter.qqnative.ui.audit

import com.blr19c.falowp.bot.adapter.qqnative.core.transport.qqDataDirectory
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sqlite.SQLiteDataSource
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection

internal fun ApplicationCall.deviceName(): String {
    val agent = request.headers[HttpHeaders.UserAgent].orEmpty()
    val browser = when {
        "Edg/" in agent -> "Edge"
        "Firefox/" in agent || "FxiOS/" in agent -> "Firefox"
        "Chrome/" in agent || "CriOS/" in agent -> "Chrome"
        "Safari/" in agent -> "Safari"
        else -> "其他客户端"
    }
    val system = listOf("iPhone", "iPad", "Android", "Windows", "Macintosh", "Linux").firstOrNull { it in agent }
    return listOfNotNull(browser, system?.replace("Macintosh", "macOS")).joinToString(" · ")
}

private class AuditEvent(val action: String, val detail: String)
private val eventKey = AttributeKey<AuditEvent>("console.audit")
private val actorKey = AttributeKey<String>("console.actor")

internal fun ApplicationCall.audit(action: String, detail: String = "") {
    attributes.put(eventKey, AuditEvent(action, detail.take(200)))
}

internal fun ApplicationCall.actor(name: String) = attributes.put(actorKey, name)

/**
 * 只记录操作元数据，禁止存储请求体、登录凭据、聊天内容和能力返回值
 */
internal object ConsoleAudit {
    private val db by lazy {
        val path = qqDataDirectory().resolve("console-audit.sqlite")
        Files.createDirectories(path.parent)
        if (!Files.exists(path)) Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        SQLiteDataSource().apply {
            url = "jdbc:sqlite:$path"
            connection.use { db ->
                db.createStatement().use {
                    it.executeUpdate(
                        """CREATE TABLE IF NOT EXISTS events (
                            id INTEGER PRIMARY KEY, time INTEGER, actor TEXT, device TEXT, address TEXT,
                            action TEXT, detail TEXT, status INTEGER)"""
                    )
                }
            }
        }
    }

    private fun prune(connection: Connection) {
        connection.prepareStatement(
            "DELETE FROM events WHERE time < ? OR id <= (SELECT MAX(id) - 500 FROM events)"
        ).use {
            it.setLong(1, System.currentTimeMillis() - 30L * 86400000)
            it.executeUpdate()
        }
    }

    suspend fun record(call: ApplicationCall) {
        val event = call.attributes.getOrNull(eventKey) ?: return
        val status = call.response.status()?.value ?: 500
        if (status == 429) return
        withContext(Dispatchers.IO) {
            try {
                db.connection.use { connection ->
                    connection.prepareStatement(
                        "INSERT INTO events(time,actor,device,address,action,detail,status) VALUES(?,?,?,?,?,?,?)"
                    ).use {
                        it.setLong(1, System.currentTimeMillis())
                        it.setString(2, call.attributes.getOrNull(actorKey) ?: "未登录")
                        it.setString(3, call.deviceName())
                        it.setString(4, call.request.local.remoteAddress)
                        it.setString(5, event.action)
                        it.setString(6, event.detail)
                        it.setInt(7, status)
                        it.executeUpdate()
                    }
                    prune(connection)
                }
            } catch (ex: Exception) {
                call.application.environment.log.warn("管理台审计记录写入失败", ex)
            }
        }
    }

    suspend fun list() = withContext(Dispatchers.IO) {
        db.connection.use { connection ->
            prune(connection)
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT * FROM events ORDER BY id DESC LIMIT 500").use { rows ->
                    buildList {
                        while (rows.next()) add(mapOf(
                            "id" to rows.getLong("id"), "time" to rows.getLong("time"),
                            "actor" to rows.getString("actor"), "device" to rows.getString("device"),
                            "address" to rows.getString("address"), "action" to rows.getString("action"),
                            "detail" to rows.getString("detail"), "status" to rows.getInt("status")
                        ))
                    }
                }
            }
        }
    }
}
