package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.actor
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
 * 管理台登录、退出和所有者身份复核
 */
internal fun Route.loginRoutes(sessions: ConsoleSessions, login: ConsoleLogin) {
    post("/api/login") {
        call.consoleRequest {
            val body = jsonBody(4096)
            require(body.path("password").isString)
            audit("密码登录")
            respond(withContext(Dispatchers.IO) { login.passwordLogin(call, body.path("password").asString()) })
        }
    }
    post("/api/activity") {
        call.consoleRequest(sessions, ConsoleRole.VIEWER) {
            sessions.activity(this)
            respond(HttpStatusCode.NoContent)
        }
    }
    post("/api/verification/options") {
        call.consoleRequest(sessions) {
            respond(mapOf("available" to withContext(Dispatchers.IO) { login.canVerifyOwner(call) }))
        }
    }
    post("/api/verification/start") {
        call.consoleRequest(sessions) {
            respond(withContext(Dispatchers.IO) { login.ownerChallenge(call) })
        }
    }
    post("/api/verification/finish") {
        call.consoleRequest(sessions) {
            audit("所有者密钥复核")
            val body = jsonBody(65536)
            withContext(Dispatchers.IO) { login.verifyOwnerKey(call, body) }
            respond(HttpStatusCode.NoContent)
        }
    }
    post("/api/logout") {
        call.consoleRequest {
            sessions.access(this)?.let { actor(it.name); audit("退出登录") }
            login.logout(this)
            respond(HttpStatusCode.NoContent)
        }
    }
    post("/api/auth/options") {
        call.consoleRequest { respond(withContext(Dispatchers.IO) { login.options(call) }) }
    }
    post("/api/auth/start") {
        call.consoleRequest {
            val body = jsonBody(1024)
            val method = body.text("method")
            require(method == "oauth" || method == "passkey")
            respond(withContext(Dispatchers.IO) { login.start(call, method, body) })
        }
    }
    post("/api/auth/finish") {
        call.consoleRequest {
            val body = jsonBody(65536)
            withContext(Dispatchers.IO) { login.finish(call, body) }
            respond(HttpStatusCode.NoContent)
        }
    }
}
