package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.actor
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.deviceName
import com.blr19c.falowp.bot.system.systemConfigProperty
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 权限逐级包含，只有管理密码能建立所有者会话
 */
internal enum class ConsoleRole {
    VIEWER, CHAT, ADMIN, OWNER
}

internal data class ConsoleAccess(
    val role: ConsoleRole, val method: String, val name: String, val expiresAt: Long, val idle: Int
)

/**
 * 会话白名单包含机器人账号和会话类型，避免跨账号或同号群聊、私聊串用
 */
internal data class ConsolePermissions(val chats: Set<String>? = null, val capabilities: Set<String>? = null) {
    fun permits(account: String?, kind: String, id: String) = chats == null || "$account/$kind/$id" in chats
}

internal fun consolePassword() = systemConfigProperty("web.auth") { "" }
    .takeUnless { it.isBlank() || it == "your_password" }

private val random = SecureRandom()
internal fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
internal fun ByteArray.base64Url(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
internal fun randomToken() = randomBytes(32).base64Url()
internal fun digest(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())

/**
 * 管理会话仅在当前进程有效，密码变更、退出或到期后失效
 * 不续期，避免后台状态轮询永久保留登录
 */
internal class ConsoleSessions {
    private val sessions = linkedMapOf<String, Session>()
    private val attempts = mutableMapOf<String, Attempt>()


    private class Session(
        val access: ConsoleAccess, val host: String, val digest: ByteArray, val credentialId: String?,
        val permissions: ConsolePermissions, val address: String, val device: String
    ) {
        val id = randomToken()
        val created = System.currentTimeMillis()
        var active = created
        var verifiedUntil = 0L
        var verifiedBy: String? = null
        fun expired(now: Long) = now >= access.expiresAt || access.idle > 0 && now - active >= access.idle * 60000L
    }
    private class Attempt(val expires: Long, var count: Int = 0)

    /**
     * 以实际连接地址限流，不信任请求中自报的代理地址
     */
    @Synchronized
    fun verify(call: ApplicationCall, supplied: String): HttpStatusCode {
        val now = System.currentTimeMillis()
        val address = call.request.local.remoteAddress
        attempts.entries.removeIf { it.value.expires <= now }
        if (address !in attempts && attempts.size >= 1024) return HttpStatusCode.TooManyRequests
        val attempt = attempts.getOrPut(address) { Attempt(now + 60000) }
        if (attempt.count >= 5) return HttpStatusCode.TooManyRequests
        val expected = consolePassword()?.let(::digest) ?: return HttpStatusCode.ServiceUnavailable
        if (!MessageDigest.isEqual(expected, digest(supplied))) {
            attempt.count++
            return HttpStatusCode.Unauthorized
        }
        attempts.remove(address)
        return HttpStatusCode.NoContent
    }

    @Synchronized
    fun login(call: ApplicationCall, supplied: String, policy: LoginPolicy): HttpStatusCode {
        val result = verify(call, supplied)
        if (result == HttpStatusCode.NoContent) issue(call, null, digest(supplied), policy)
        return result
    }

    @Synchronized
    fun login(call: ApplicationCall, credential: LoginCredential, ownerDigest: ByteArray, policy: LoginPolicy) {
        if (credential.role == ConsoleRole.OWNER || !MessageDigest.isEqual(ownerDigest, consolePassword()?.let(::digest))) {
            throw SecurityException()
        }
        issue(call, credential, ownerDigest, policy)
    }

    private fun issue(call: ApplicationCall, entry: LoginCredential?, hash: ByteArray, policy: LoginPolicy) {
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value.expired(now) }
        sessions.remove(token(call))
        if (sessions.size >= 32) sessions.remove(sessions.keys.first())
        val token = randomToken()
        val access = ConsoleAccess(
            entry?.role ?: ConsoleRole.OWNER, entry?.kind ?: "password", entry?.name ?: "所有者",
            now + policy.minutes * 60000L, policy.idle
        )
        sessions[token] = Session(
            access, call.request.headers[HttpHeaders.Host].orEmpty(), hash, entry?.id,
            entry?.permissions ?: ConsolePermissions(), call.request.local.remoteAddress, call.deviceName()
        )
        call.actor(access.name)
        call.consoleCookie(COOKIE, token, policy.minutes * 60)
    }

    /**
     * 复核只在当前所有者会话生效，后续请求不延长有效期
     */
    @Synchronized
    fun verified(call: ApplicationCall): Boolean {
        if (access(call)?.role != ConsoleRole.OWNER) return false
        return (sessions[token(call)]?.verifiedUntil ?: 0L) > System.currentTimeMillis()
    }

    @Synchronized
    fun confirm(call: ApplicationCall, credential: String? = null) {
        if (access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        val session = sessions[token(call)] ?: throw SecurityException()
        session.verifiedUntil = minOf(session.access.expiresAt, System.currentTimeMillis() + 5 * 60_000L)
        session.verifiedBy = credential
    }

    @Synchronized
    fun verifyOwner(call: ApplicationCall, supplied: String): HttpStatusCode {
        if (access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        if (supplied.isEmpty()) {
            return if (verified(call)) HttpStatusCode.NoContent else HttpStatusCode.Forbidden
        }
        val result = verify(call, supplied)
        if (result == HttpStatusCode.NoContent) confirm(call)
        return if (result == HttpStatusCode.Unauthorized) HttpStatusCode.Forbidden else result
    }

    @Synchronized
    fun devices(call: ApplicationCall): List<Map<String, Any>> {
        val now = System.currentTimeMillis()
        val hash = digest(consolePassword() ?: throw SecurityException())
        sessions.entries.removeIf { it.value.expired(now) || !MessageDigest.isEqual(hash, it.value.digest) }
        val current = token(call)
        return sessions.map { (val key, val session = value) ->
            mapOf(
                "id" to session.id, "current" to (key == current), "access" to session.access,
                "created" to session.created, "device" to session.device, "address" to session.address
            )
        }.sortedByDescending { it["current"] == true }
    }

    @Synchronized
    fun terminate(call: ApplicationCall, id: String?) {
        if (access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        val current = token(call)
        sessions.entries.removeIf { (val key, val session = value) ->
            key != current && (id == null || session.id == id)
        }
    }

    @Synchronized
    fun activity(call: ApplicationCall) {
        if (access(call) != null) sessions[token(call)]?.active = System.currentTimeMillis()
    }

    @Synchronized
    fun permissions(call: ApplicationCall): ConsolePermissions {
        if (!valid(call)) throw SecurityException()
        return sessions[token(call)]?.permissions ?: throw SecurityException()
    }

    @Synchronized
    fun credentialId(call: ApplicationCall): String {
        if (!valid(call)) throw SecurityException()
        return sessions[token(call)]?.credentialId ?: throw SecurityException()
    }

    fun token(call: ApplicationCall) = call.request.cookies[COOKIE]

    @Synchronized
    fun access(call: ApplicationCall): ConsoleAccess? {
        val token = token(call) ?: return null
        val session = sessions[token] ?: return null
        if (session.host != call.request.headers[HttpHeaders.Host]) return null
        if (!session.expired(System.currentTimeMillis()) &&
            consolePassword()?.let { MessageDigest.isEqual(session.digest, digest(it)) } == true
        ) return session.access
        sessions.remove(token)
        return null
    }

    fun valid(call: ApplicationCall) = access(call) != null

    @Synchronized
    fun revoke(id: String) {
        sessions.entries.removeIf { it.value.credentialId == id }
        sessions.values.filter { it.verifiedBy == id }.forEach { it.verifiedUntil = 0 }
    }

    @Synchronized
    fun logout(call: ApplicationCall) {
        sessions.remove(token(call))
        call.consoleCookie(COOKIE, "", 0)
    }

    private companion object {
        const val COOKIE = "falowp_qq_session"
    }
}

internal fun ApplicationCall.consoleCookie(name: String, value: String, lifetime: Int) {
    response.cookies.append(
        Cookie(
            name, value, path = "/qq-native/", maxAge = lifetime, httpOnly = true,
            secure = request.headers[HttpHeaders.Origin]?.startsWith("https://") == true,
            extensions = mapOf("SameSite" to "Strict")
        )
    )
}
