package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleLogin
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.capability.ConsoleCapabilities
import com.blr19c.falowp.bot.adapter.qqnative.ui.capability.ConsoleConfig
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.jsonBody
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import com.blr19c.falowp.bot.system.web.respondCapability
import io.ktor.http.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 能力目录、调用和运行配置
 */
internal fun Route.capabilityRoutes(sessions: ConsoleSessions, login: ConsoleLogin, status: () -> QQNativeStatus) {
    val config = ConsoleConfig()
    get("/api/settings/config") {
        call.consoleRequest(sessions) {
            ConsoleCapabilities.checkConfigAccess(sessions, this)
            respond(config.entries())
        }
    }
    get("/api/capabilities") {
        call.consoleRequest(sessions, ConsoleRole.ADMIN) { respond(ConsoleCapabilities.list(sessions, this)) }
    }
    post("/api/invoke/challenge") {
        call.consoleRequest(sessions, ConsoleRole.ADMIN) {
            val body = jsonBody(256 * 1024)
            val action = ConsoleCapabilities.resolve(body, status(), sessions, this)
            if (!action.requiresPassword) throw SecurityException()
            respond(login.challenge(this, body))
        }
    }
    post("/api/invoke") {
        call.consoleRequest(sessions, ConsoleRole.ADMIN) {
            val body = jsonBody(256 * 1024)
            val access = sessions.access(this) ?: throw SecurityException()
            val invocation = if (body.has("assertion")) body.path("invocation") else body
            audit("能力调用")
            val action = ConsoleCapabilities.resolve(invocation, status(), sessions, this)
            audit("能力调用", invocation.text("id", 160))
            if (action.requiresPassword) {
                if (access.role == ConsoleRole.OWNER) {
                    val verified = sessions.verifyOwner(this, body.path("password").asString(""))
                    if (verified != HttpStatusCode.NoContent) return@consoleRequest respond(verified)
                } else withContext(Dispatchers.IO) { login.verifyInvocation(call, invocation, body.path("assertion")) }
            }
            if (!sessions.valid(this)) throw SecurityException()
            val input = invocation.path("input")
            respondCapability {
                if (invocation.path("id").asString() == "system.config.update") {
                    val expected = invocation.get("expected")
                    if (expected != null) ConsoleCapabilities.checkConfigAccess(sessions, this)
                    config.update(action, input, expected) ?: return@consoleRequest respond(HttpStatusCode.Conflict)
                } else action.run(input)
            }
        }
    }
}
