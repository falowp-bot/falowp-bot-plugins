package com.blr19c.falowp.bot.adapter.qqnative.ui

import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleLogin
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.chat.chatAccount
import com.blr19c.falowp.bot.adapter.qqnative.ui.route.*
import com.blr19c.falowp.bot.adapter.qqnative.ui.system.SystemUpdates
import com.blr19c.falowp.bot.adapter.qqnative.ui.system.systemSnapshot
import com.blr19c.falowp.bot.system.botDisplayName
import com.blr19c.falowp.bot.system.systemZoneOffset
import com.blr19c.falowp.bot.system.web.WebServer
import io.ktor.http.*
import io.ktor.server.http.content.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

/**
 * 注册QQ Native管理台路由，共享同一组登录凭据和会话
 */
internal fun registerSessionRoutes(status: () -> QQNativeStatus) {
    val sessions = ConsoleSessions()
    val login = ConsoleLogin(sessions)
    WebServer.registerRoute {
        get("/qq-native") { call.respondRedirect("qq-native/") }
        route("/qq-native") {
            loginRoutes(sessions, login)
            settingsRoutes(sessions, login, status)
            capabilityRoutes(sessions, login, status)
            chatRoutes(sessions, status)
            get("/status") {
                call.consoleRequest(sessions, ConsoleRole.VIEWER) {
                    val access = sessions.access(this) ?: throw SecurityException()
                    val current = status()
                    val session = when (access.role) {
                        ConsoleRole.OWNER -> current
                        ConsoleRole.VIEWER -> null
                        else -> current.copy(qr = null, message = "")
                    }
                    val changes = if (session?.phase == QQNativeSessionPhase.ONLINE && !session.restricted) {
                        val permissions = sessions.permissions(this)
                        session.chatAccount(session.accountId).changes.snapshot().filterKeys { key ->
                            permissions.permits(session.accountId, key.substringBefore('/'), key.substringAfter('/'))
                        }
                    } else emptyMap()
                    respond(
                        mapOf(
                            "access" to access, "session" to session, "botName" to botDisplayName(),
                            "zoneOffsetSeconds" to systemZoneOffset().totalSeconds,
                            "verified" to sessions.verified(this), "changes" to changes
                        )
                    )
                }
            }
            get("/api/system/version") {
                call.consoleRequest(sessions, ConsoleRole.VIEWER) {
                    respond(SystemUpdates.lookup(request.queryParameters["refresh"] == "true"))
                }
            }
            get("/api/system") {
                call.consoleRequest(sessions, ConsoleRole.VIEWER) { respond(systemSnapshot()) }
            }
        }
        //静态页面仅包含登录入口，二维码和运行数据均需通过会话校验
        staticResources("/qq-native/", "qq-native/ui") {
            modify { _, call ->
                call.response.header("X-Frame-Options", "DENY")
                call.response.header("X-Content-Type-Options", "nosniff")
                call.response.header("Referrer-Policy", "no-referrer")
                call.response.header(HttpHeaders.CacheControl, "no-cache")
                call.response.header(
                    "Content-Security-Policy",
                    "default-src 'self'; img-src 'self' data: blob: https://q1.qlogo.cn https://p.qlogo.cn; " +
                            "media-src 'self' blob:; style-src 'self' 'unsafe-inline'; object-src 'none'; " +
                            "frame-ancestors 'none'; form-action 'self'; base-uri 'none'"
                )
            }
        }
    }
}
