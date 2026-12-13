package com.blr19c.falowp.bot.adapter.qqnative.ui.audit

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

internal data class AuditRecord(
    val time: Long,
    val actor: String,
    val device: String,
    val address: String,
    val action: String,
    val detail: String,
    val status: Int,
    val id: Long = 0
)

internal interface AuditStore {
    fun append(record: AuditRecord)
    fun list(): List<AuditRecord>

    companion object {
        const val LIMIT = 500
        fun cutoff() = System.currentTimeMillis() - 30L * 86400000
    }
}

/**
 * 只记录操作元数据，禁止存储请求体、登录凭据、聊天内容和能力返回值
 */
internal object ConsoleAudit {
    private val store by lazy {
        val storage = NativeStorage.current
        if (storage.shared) ExposedAuditStore(storage) else SQLiteAuditStore(storage.root.resolve("console-audit.sqlite"))
    }

    suspend fun record(call: ApplicationCall) {
        val event = call.attributes.getOrNull(eventKey) ?: return
        val status = call.response.status()?.value ?: 500
        if (status == 429) return
        withContext(Dispatchers.IO) {
            try {
                val record = AuditRecord(
                    System.currentTimeMillis(), call.attributes.getOrNull(actorKey) ?: "未登录",
                    call.deviceName(), call.request.local.remoteAddress, event.action, event.detail, status
                )
                store.append(record)
            } catch (ex: Exception) {
                call.application.environment.log.warn("管理台审计记录写入失败", ex)
            }
        }
    }

    suspend fun list(): List<AuditRecord> = withContext(Dispatchers.IO) { store.list() }
}
