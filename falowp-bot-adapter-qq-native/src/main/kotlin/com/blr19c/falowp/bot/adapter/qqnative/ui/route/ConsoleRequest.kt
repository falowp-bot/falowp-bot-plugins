package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.ConsoleAudit
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.actor
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import com.blr19c.falowp.bot.system.capability.core.CapabilityTimeoutException
import com.webauthn4j.converter.exception.DataConversionException
import com.webauthn4j.verifier.exception.VerificationException
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * 浏览器仅允许同源访问，反向代理需保留原始Host。HTTP仅供本机调试
 */
private fun ApplicationRequest.sameOrigin(): Boolean {
    if (headers[ConsoleHeaders.UI] != "1") return false
    if (headers[ConsoleHeaders.FETCH_SITE]?.let { it != "same-origin" } == true) return false
    val origin = headers[HttpHeaders.Origin] ?: return httpMethod == HttpMethod.Get
    val host = headers[HttpHeaders.Host] ?: return false
    return origin == "https://$host" || origin == "http://$host" && host.substringBefore(':') in setOf("localhost", "127.0.0.1")
}

/**
 * 统一校验请求来源和访问权限，记录操作结果
 */
internal suspend fun ApplicationCall.consoleRequest(
    sessions: ConsoleSessions? = null, required: ConsoleRole = ConsoleRole.OWNER, block: suspend ApplicationCall.() -> Unit
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    response.header("X-Content-Type-Options", "nosniff")
    if (!request.sameOrigin()) return respond(HttpStatusCode.Forbidden)
    if (sessions != null) {
        (val role, val name) = sessions.access(this) ?: return respond(HttpStatusCode.Unauthorized)
        if (role < required) return respond(HttpStatusCode.Forbidden)
        actor(name)
    }
    try {
        block()
    } catch (_: VerificationException) {
        respond(HttpStatusCode.Forbidden)
    } catch (_: DataConversionException) {
        respond(HttpStatusCode.BadRequest)
    } catch (_: SecurityException) {
        respond(HttpStatusCode.Forbidden)
    } catch (_: IllegalArgumentException) {
        respond(HttpStatusCode.BadRequest)
    } catch (_: CapabilityTimeoutException) {
        respond(HttpStatusCode.GatewayTimeout)
    } catch (_: TimeoutCancellationException) {
        respond(HttpStatusCode.GatewayTimeout)
    } catch (ex: CancellationException) {
        throw ex
    } catch (_: Exception) {
        if (!response.isCommitted) respond(HttpStatusCode.ServiceUnavailable)
    } finally {
        ConsoleAudit.record(this)
    }
}
