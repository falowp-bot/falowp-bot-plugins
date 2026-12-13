package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.ConsoleAudit
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleLogin
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.jsonBody
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 登录方式、设备和操作记录
 */
internal fun Route.settingsRoutes(sessions: ConsoleSessions, login: ConsoleLogin) {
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
