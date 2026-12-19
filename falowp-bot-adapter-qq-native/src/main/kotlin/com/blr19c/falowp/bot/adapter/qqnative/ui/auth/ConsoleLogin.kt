package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.actor
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import com.blr19c.falowp.bot.system.botDisplayName
import io.ktor.http.*
import io.ktor.server.application.*
import tools.jackson.databind.JsonNode
import java.net.URI
import java.security.MessageDigest

private const val FLOW_COOKIE = "falowp_qq_login"
private const val FLOW_SECONDS = 180
private const val PASSKEY_HINT = "falowp_qq_passkeys"
private const val HINT_SECONDS = 90 * 24 * 60 * 60

/**
 * 仅记录本浏览器使用过的设备密钥摘要，用于选择登录提示，不参与身份验证
 */
private fun ApplicationCall.passkeyHints() = request.cookies[PASSKEY_HINT]?.split('.')?.toSet().orEmpty()

private fun ApplicationCall.rememberPasskey(credential: JsonNode, entry: LoginCredential) {
    if (credential.path("authenticatorAttachment").asString("") != "platform") return
    val hint = digest(entry.id).base64Url()
    val previous = passkeyHints().filter { it.length == 43 && it != hint }
    consoleCookie(PASSKEY_HINT, (previous.takeLast(63) + hint).joinToString("."), HINT_SECONDS)
}

/**
 * 挑战只在当前进程、当前浏览器和发起站点有效，验证前即消费
 */
private class LoginFlow(
    val origin: String,
    val passwordHash: ByteArray,
    val owner: String? = null,
    val registration: LoginCredential? = null,
    val app: OAuthApp? = null
) {
    val challenge = if (owner != null && app != null) "bind." + randomToken() else randomToken()
    val verifier = randomToken()
    val expires = System.currentTimeMillis() + FLOW_SECONDS * 1000L
}

/**
 * 仅当前所有者会话可确认，实际账号始终由璃光返回
 */
private class PendingBinding(val app: OAuthApp, val profile: LiguangProfile) {
    val id = randomToken()
    val expires = System.currentTimeMillis() + FLOW_SECONDS * 1000L
}

private fun ApplicationCall.loginOrigin(): String {
    val origin = requireNotNull(request.headers[HttpHeaders.Origin])
    val uri = URI.create(origin)
    require(uri.host != null && uri.userInfo == null && uri.path.isEmpty() && uri.query == null && uri.fragment == null)
    return origin
}

private class InvocationCheck(val origin: String, val hash: ByteArray?) {
    val challenge = randomToken()
    val expires = System.currentTimeMillis() + 120000
}

/**
 * 管理登录挑战、凭据绑定和敏感操作复核
 */
internal class ConsoleLogin(private val sessions: ConsoleSessions) {
    private val store = ConsoleLoginStore()
    private val pending = mutableMapOf<String, LoginFlow>()
    private val checks = mutableMapOf<String, InvocationCheck>()
    private val bindings = mutableMapOf<String, PendingBinding>()

    private fun password() = consolePassword() ?: throw SecurityException()
    private fun settings() = store.read(password()) ?: throw SecurityException()

    @Synchronized
    fun passwordLogin(call: ApplicationCall, supplied: String): HttpStatusCode {
        val policy = consolePassword()?.let { store.read(it) }?.policy ?: LoginPolicy()
        return sessions.login(call, supplied, policy)
    }

    @Synchronized
    fun options(call: ApplicationCall): Map<String, Any> {
        val origin = call.loginOrigin()
        val settings = consolePassword()?.let { store.read(it) }
        val keys = settings?.takeIf { it.policy.passkeys }?.credentials.orEmpty()
            .filter { (val kind, val site = origin) -> kind == "passkey" && site == origin }
        val hints = call.passkeyHints()
        return mapOf(
            "botName" to botDisplayName(),
            "minutes" to (settings?.policy?.minutes ?: 30),
            "passkey" to keys.isNotEmpty(),
            "preferPasskey" to keys.any { digest(it.id).base64Url() in hints },
            "oauth" to (settings?.app?.let { it.enabled && it.origin == origin } == true &&
                    settings.credentials.any { (val kind, val site = origin) -> kind == "oauth" && site == origin })
        )
    }

    @Synchronized
    fun view(): Map<String, Any?> {
        (val policy, val app, val credentials) = store.read(password()) ?: return mapOf("locked" to true)
        return mapOf(
            "policy" to policy,
            "app" to app?.let {
                mapOf("clientId" to it.clientId, "origin" to it.origin, "enabled" to it.enabled)
            },
            "credentials" to credentials.map { it.toView() }
        )
    }

    /**
     * 管理台只展示绑定信息，通行密钥的凭证标识和密钥数据不返回给前端
     */
    private fun LoginCredential.toView(): Map<String, Any?> = mapOf(
        "id" to id, "name" to name, "kind" to kind, "role" to role,
        "origin" to origin, "createdAt" to createdAt, "permissions" to permissions,
        "ownerVerification" to ownerVerification,
        "subject" to subject.takeIf { kind == "oauth" }
    )

    @Synchronized
    fun change(call: ApplicationCall, body: JsonNode) {
        if (sessions.access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        val password = password()
        val origin = call.loginOrigin()
        val before = store.read(password)
        val action = body.text("action")
        when (action) {
            "terminate", "terminateOthers" -> {
                val id = if (action == "terminate") body.text("id") else null
                val device = sessions.devices(call).firstOrNull { it["id"] == id }
                call.audit("远程退出", if (id == null) "全部其他设备" else device?.get("device").toString())
                sessions.terminate(call, id)
                return
            }
        }
        if (before == null) {
            require(action == "reset")
            store.write(password, LoginSettings(), reset = true)
            pending.clear()
            bindings.clear()
            return
        }
        val items = before.credentials
        val after = when (action) {
            "policy" -> {
                val minutes = body.text("minutes").toInt()
                val idle = body.text("idle").toInt()
                require(minutes in setOf(15, 30, 60, 120, 480) && idle in setOf(0, 5, 10, 15, 30) && idle <= minutes)
                require(body.path("passkeys").isBoolean)
                before.copy(policy = LoginPolicy(minutes, idle, body.path("passkeys").asBoolean()))
            }
            "configure" -> {
                val id = body.text("clientId", 256)
                require(':' !in id && body.path("enabled").isBoolean)
                val existing = before.app?.takeIf { it.clientId == id && it.origin == origin }
                require(existing != null || items.none { it.kind == "oauth" })
                val secret = body.path("secret").asString("").trim().ifEmpty { existing?.secret.orEmpty() }
                require(secret.length in 1..2048)
                val app = OAuthApp(id, secret, origin, body.path("enabled").asBoolean())
                before.copy(app = app)
            }
            "disconnect" -> {
                require(before.app != null && items.none { it.kind == "oauth" })
                before.copy(app = null)
            }
            "allow" -> {
                val binding = bindings[sessions.token(call)] ?: throw IllegalArgumentException()
                require(binding.id == body.text("bindingId") && binding.expires > System.currentTimeMillis())
                require(binding.app === before.app && binding.app.origin == origin && items.size < 64)
                (val name, val subject) = binding.profile
                require(items.none { (val kind, val saved = subject) -> kind == "oauth" && saved == subject })
                call.audit("添加璃光账号", name)
                val role = body.role()
                val credential = LoginCredential(randomToken(), "oauth", name, role, subject, origin,
                    permissions = body.permissions(role))
                before.copy(credentials = items + credential)
            }
            "role", "remove" -> {
                val id = body.text("id")
                val selected = items.singleOrNull { it.id == id } ?: throw IllegalArgumentException()
                call.audit(if (action == "remove") "撤销登录权限" else "更改权限", selected.name)
                if (action == "remove") before.copy(credentials = items - selected) else {
                    val role = body.role(selected)
                    val trusted = body.path("ownerVerification").asBoolean(selected.ownerVerification)
                    require(!trusted || selected.kind == "passkey")
                    val updated = selected.copy(role = role, permissions = body.permissions(role), ownerVerification = trusted)
                    before.copy(credentials = items.map { if (it == selected) updated else it })
                }
            }
            else -> throw IllegalArgumentException()
        }
        store.write(password, after)
        if (before.policy != after.policy) sessions.terminate(call, null)
        checks.clear()
        pending.clear()
        bindings.clear()
        val disablePasskeys = before.policy.passkeys && !after.policy.passkeys
        for (entry in items) {
            val disabled = when (entry.kind) {
                "oauth" -> action == "configure"
                "passkey" -> disablePasskeys
                else -> false
            }
            if (disabled || entry !in after.credentials) sessions.revoke(entry.id)
        }
    }

    @Synchronized
    fun start(call: ApplicationCall, purpose: String, body: JsonNode): Map<String, Any> {
        val origin = call.loginOrigin()
        val password = password()
        (val credentials, val policy, val configuredApp = app) = store.read(password) ?: throw SecurityException()
        val items = credentials.filter { it.origin == origin }
        val now = System.currentTimeMillis()
        pending.entries.removeIf { it.value.expires <= now }
        bindings.entries.removeIf { it.value.expires <= now }
        val cookie = call.request.cookies[FLOW_COOKIE]
        if (cookie != null) pending.remove(cookie)
        require(pending.size < 256)
        val flow = when (purpose) {
            "register" -> {
                require(sessions.access(call)?.role == ConsoleRole.OWNER && credentials.size < 64)
                val role = body.role()
                val trusted = body.path("ownerVerification").asBoolean(false)
                val entry = LoginCredential(randomToken(), "passkey", body.text("name", 40), role, "", origin,
                    permissions = body.permissions(role), ownerVerification = trusted)
                LoginFlow(origin, digest(password), sessions.token(call), entry)
            }
            "passkey" -> {
                require(policy.passkeys && items.any { it.kind == "passkey" })
                LoginFlow(origin, digest(password))
            }
            "bind" -> {
                if (sessions.access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
                val app = configuredApp ?: throw SecurityException()
                require(app.origin == origin && credentials.size < 64)
                val owner = requireNotNull(sessions.token(call))
                bindings.remove(owner)
                LoginFlow(origin, digest(password), owner, app = app)
            }
            "oauth" -> {
                val app = configuredApp ?: throw SecurityException()
                if (app.origin != origin || !app.enabled || items.none { it.kind == "oauth" }) throw SecurityException()
                LoginFlow(origin, digest(password), app = app)
            }
            else -> throw IllegalArgumentException()
        }
        val token = randomToken()
        pending[token] = flow
        call.consoleCookie(FLOW_COOKIE, token, FLOW_SECONDS)
        if (flow.app != null) return mapOf("url" to LiguangOAuth.authorize(flow.app, flow.challenge, flow.verifier))
        return buildMap {
            put("challenge", flow.challenge)
            flow.registration?.let {
                put("botName", botDisplayName())
                put("handle", it.id)
                put("exclude", items.filter { key -> key.kind == "passkey" }.map { key -> key.subject })
            }
        }
    }

    @Synchronized
    fun logout(call: ApplicationCall) {
        pending.remove(call.request.cookies[FLOW_COOKIE])
        call.consoleCookie(FLOW_COOKIE, "", 0)
        checks.remove(sessions.token(call))
        bindings.remove(sessions.token(call))
        sessions.logout(call)
    }

    @Synchronized
    private fun consume(call: ApplicationCall): LoginFlow {
        val flow = pending.remove(call.request.cookies[FLOW_COOKIE]) ?: throw SecurityException()
        call.consoleCookie(FLOW_COOKIE, "", 0)
        if (flow.origin != call.loginOrigin() || flow.expires <= System.currentTimeMillis() ||
            !MessageDigest.isEqual(flow.passwordHash, digest(password()))
        ) throw SecurityException()
        return flow
    }

    suspend fun finish(call: ApplicationCall, body: JsonNode) {
        val flow = consume(call)
        call.audit("登录验证")
        if (flow.registration != null) {
            call.actor(sessions.access(call)?.name ?: throw SecurityException())
            call.audit("添加通行密钥", flow.registration.name)
        } else call.audit(if (flow.app == null) "通行密钥登录" else "璃光登录")
        if (flow.app == null) {
            completePasskey(call, flow, body.path("credential"))
            return
        }
        if (flow.owner != null) throw SecurityException()
        val profile = exchange(flow, body)
        completeOAuth(call, flow, profile.subject)
    }

    suspend fun finishBinding(call: ApplicationCall, body: JsonNode): Map<String, String> {
        val flow = consume(call)
        if (flow.owner == null || flow.owner != sessions.token(call) || flow.app == null) throw SecurityException()
        val profile = exchange(flow, body)
        return preview(call, flow, profile)
    }

    private suspend fun exchange(flow: LoginFlow, body: JsonNode): LiguangProfile {
        if (flow.challenge != body.text("state")) throw SecurityException()
        return LiguangOAuth.profile(requireNotNull(flow.app), body.text("code", 2048), flow.verifier)
    }

    /**
     * 授权回调只生成待确认资料，保留原所有者会话，所有者复核身份并确认后才写入白名单
     */
    @Synchronized
    private fun preview(call: ApplicationCall, flow: LoginFlow, profile: LiguangProfile): Map<String, String> {
        val owner = flow.owner ?: throw SecurityException()
        val app = flow.app ?: throw SecurityException()
        if (owner != sessions.token(call) || sessions.access(call)?.role != ConsoleRole.OWNER ||
            settings().app !== app || flow.expires <= System.currentTimeMillis()
        ) throw SecurityException()
        val binding = PendingBinding(app, profile)
        bindings[owner] = binding
        return mapOf("bindingId" to binding.id, "name" to profile.name, "subject" to profile.subject)
    }

    /**
     * 换取用户资料时不持有锁。回到临界区后再次检查应用和白名单，禁止首次登录自动注册
     */
    @Synchronized
    private fun completeOAuth(call: ApplicationCall, flow: LoginFlow, sub: String) {
        (val app, val credentials, val policy) = settings()
        if (app !== flow.app || flow.expires <= System.currentTimeMillis()) throw SecurityException()
        val entry = credentials.singleOrNull { (val kind, val origin, val subject) ->
            kind == "oauth" && origin == flow.origin && subject == sub
        } ?: throw SecurityException()
        sessions.login(call, entry, flow.passwordHash, policy)
    }

    @Synchronized
    private fun completePasskey(call: ApplicationCall, flow: LoginFlow, credential: JsonNode) {
        val settings = settings()
        val rawId = credential.text("rawId", 2048)
        require(credential.text("type") == "public-key" && credential.text("id", 2048) == rawId)
        val entry = flow.registration
        if (entry != null) {
            if (flow.owner != sessions.token(call) || sessions.access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
            require(settings.credentials.size < 64 && settings.credentials.none { (val kind, val subject) ->
                kind == "passkey" && subject == rawId
            })
            val key = ConsolePasskeys.register(flow.origin, flow.challenge, credential, entry.id)
            val registered = entry.copy(subject = rawId, key = key)
            store.write(password(), settings.copy(credentials = settings.credentials + registered))
            call.rememberPasskey(credential, registered)
        } else {
            if (!settings.policy.passkeys) throw SecurityException()
            val saved = settings.credentials.singleOrNull { (val kind, val origin, val subject) ->
                kind == "passkey" && origin == flow.origin && subject == rawId
            } ?: throw SecurityException()
            val key = ConsolePasskeys.verify(flow.origin, flow.challenge, credential, requireNotNull(saved.key))
            if (key != saved.key) {
                store.write(password(), settings.copy(credentials = settings.credentials.map {
                    if (it == saved) it.copy(key = key) else it
                }))
            }
            sessions.login(call, saved, flow.passwordHash, settings.policy)
            call.rememberPasskey(credential, saved)
        }
    }

    /**
     * 复核密钥必须由所有者单独授权，登录角色本身不授予复核权
     */
    private fun ownerKeys(call: ApplicationCall): List<LoginCredential> {
        if (sessions.access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        val origin = call.loginOrigin()
        (val policy, val credentials) = store.read(password()) ?: return emptyList()
        if (!policy.passkeys) return emptyList()
        return credentials.filter { (val kind, val site = origin, val ownerVerification) ->
            kind == "passkey" && site == origin && ownerVerification
        }
    }

    @Synchronized
    fun canVerifyOwner(call: ApplicationCall) = ownerKeys(call).isNotEmpty()

    @Synchronized
    fun ownerChallenge(call: ApplicationCall): Map<String, Any> {
        val keys = ownerKeys(call)
        if (keys.isEmpty()) return mapOf("keys" to emptyList<String>())
        val check = newCheck(call, null)
        return mapOf("challenge" to check.challenge, "keys" to keys.map { it.subject })
    }

    @Synchronized
    fun verifyOwnerKey(call: ApplicationCall, response: JsonNode) {
        val check = checks.remove(sessions.token(call)) ?: throw SecurityException()
        if (check.hash != null) throw SecurityException()
        val entry = ownerKeys(call).singleOrNull { it.subject == response.path("rawId").asString("") }
            ?: throw SecurityException()
        verifyKey(check, entry, response)
        sessions.confirm(call, entry.id)
    }

    private fun sessionKey(call: ApplicationCall): LoginCredential {
        val credentialId = sessions.credentialId(call)
        (val policy, val credentials) = settings()
        if (!policy.passkeys) throw SecurityException()
        val site = call.loginOrigin()
        return credentials.singleOrNull { (val kind, val id, val origin, val role) ->
            kind == "passkey" && id == credentialId && origin == site && role == ConsoleRole.ADMIN
        } ?: throw SecurityException()
    }

    /**
     * 二次验证限定到当前会话、密钥和完整调用参数，验证前消费，无法用于登录
     */
    @Synchronized
    fun challenge(call: ApplicationCall, invocation: JsonNode): Map<String, String> {
        val entry = sessionKey(call)
        val check = newCheck(call, digest(invocation.toString()))
        return mapOf("challenge" to check.challenge, "key" to entry.subject)
    }

    private fun newCheck(call: ApplicationCall, hash: ByteArray?): InvocationCheck {
        val check = InvocationCheck(call.loginOrigin(), hash)
        checks.entries.removeIf { it.value.expires <= System.currentTimeMillis() }
        require(checks.size < 64)
        checks[requireNotNull(sessions.token(call))] = check
        return check
    }

    @Synchronized
    fun verifyInvocation(call: ApplicationCall, invocation: JsonNode, response: JsonNode) {
        val check = checks.remove(sessions.token(call)) ?: throw SecurityException()
        if (check.hash == null || !MessageDigest.isEqual(check.hash, digest(invocation.toString()))) throw SecurityException()
        verifyKey(check, sessionKey(call), response)
    }

    private fun verifyKey(check: InvocationCheck, entry: LoginCredential, response: JsonNode) {
        if (entry.origin != check.origin || check.expires <= System.currentTimeMillis() ||
            response.path("rawId").asString("") != entry.subject || response.path("id").asString("") != entry.subject ||
            response.path("type").asString("") != "public-key"
        ) throw SecurityException()
        val key = ConsolePasskeys.verify(entry.origin, check.challenge, response, requireNotNull(entry.key), true)
        if (key != entry.key) {
            val settings = settings()
            store.write(password(), settings.copy(credentials = settings.credentials.map {
                if (it == entry) entry.copy(key = key) else it
            }))
        }
    }

}
