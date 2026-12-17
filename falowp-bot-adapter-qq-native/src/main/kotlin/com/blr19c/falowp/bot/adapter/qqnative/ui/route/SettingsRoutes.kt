package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeDeviceStore
import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.ConsoleAudit
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleLogin
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.chat.chatAccount
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.jsonBody
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 登录方式、设备和操作记录
 */
internal fun Route.settingsRoutes(sessions: ConsoleSessions, login: ConsoleLogin, status: () -> QQNativeStatus) {
    get("/api/settings/requests") {
        call.consoleRequest(sessions) {
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            respond(mapOf("restriction" to account.diagnostics.restriction, "requests" to account.diagnostics.snapshot()))
        }
    }
    post("/api/settings/requests/resume") {
        call.consoleRequest(sessions) {
            val body = jsonBody(2048)
            audit("恢复 QQ 业务请求")
            val result = sessions.verifyOwner(this, body.path("password").asString(""))
            if (result != HttpStatusCode.NoContent) return@consoleRequest respond(result)
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            account.diagnostics.resume(body.text("revision", 64))
            respond(HttpStatusCode.NoContent)
        }
    }
    get("/api/settings/ntqq") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            val storage = NativeStorage.current
            val backend = when {
                !storage.persistHistory -> "memory"
                storage.shared -> "db"
                else -> "sqlite"
            }
            respond(mapOf(
                "revision" to QQNativeApplication.client.restartRevision(account.id),
                "backend" to backend, "retentionDays" to storage.settings.retentionDays
            ))
        }
    }
    post("/api/settings/ntqq/restart") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val body = jsonBody(8192)
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            audit("重启 NTQQ", account.id)
            val result = sessions.verifyOwner(this, body.path("password").asString(""))
            if (result != HttpStatusCode.NoContent) return@consoleRequest respond(result)
            val accepted = QQNativeApplication.client.restart(account.id, body.text("revision", 64))
            respond(if (accepted) HttpStatusCode.Accepted else HttpStatusCode.Conflict)
        }
    }
    get("/api/settings/qq-device") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            respond(withContext(Dispatchers.IO) { NativeDeviceStore.current.view() })
        }
    }
    post("/api/settings/qq-device") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val body = jsonBody(8192)
            audit("修改QQ登录设备")
            val result = sessions.verifyOwner(this, body.path("password").asString(""))
            if (result != HttpStatusCode.NoContent) return@consoleRequest respond(result)
            val updated = withContext(Dispatchers.IO) {
                NativeDeviceStore.current.update(body.text("revision"), body.text("hostname", 64), body.text("release"))
            }
            respond(if (updated) HttpStatusCode.NoContent else HttpStatusCode.Conflict)
        }
    }
    get("/api/settings/devices") {
        call.consoleRequest(sessions) { respond(sessions.devices(this)) }
    }
    get("/api/settings/audit") {
        call.consoleRequest(sessions) { respond(ConsoleAudit.list()) }
    }
    post("/api/settings/oauth/start") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val body = jsonBody(1024)
            respond(withContext(Dispatchers.IO) { login.start(call, "bind", body) })
        }
    }
    post("/api/settings/oauth/finish") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val body = jsonBody(8192)
            respond(withContext(Dispatchers.IO) { login.finishBinding(call, body) })
        }
    }
    get("/api/settings") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            respond(withContext(Dispatchers.IO) { login.view() })
        }
    }
    post("/api/settings") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val body = jsonBody(128 * 1024)
            audit(when (body.text("action")) {
                "configure" -> "配置璃光登录"
                "disconnect" -> "移除璃光应用"
                "reset" -> "重置登录配置"
                "policy" -> "修改登录策略"
                "register" -> "申请绑定密钥"
                else -> "管理登录权限"
            })
            val result = sessions.verifyOwner(this, body.path("password").asString(""))
            if (result != HttpStatusCode.NoContent) return@consoleRequest respond(result)
            if (sessions.access(this)?.role != ConsoleRole.OWNER) throw SecurityException()
            if (body.text("action") == "register") {
                respond(withContext(Dispatchers.IO) { login.start(call, "register", body) })
            } else {
                withContext(Dispatchers.IO) { login.change(call, body) }
                respond(HttpStatusCode.NoContent)
            }
        }
    }
}
