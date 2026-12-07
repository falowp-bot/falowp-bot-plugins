package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import io.ktor.http.*
import io.ktor.server.application.*
import java.security.MessageDigest

/**
 * 接入凭据和Origin检查
 */
internal object AiAccessAuthentication {
    fun authenticate(call: ApplicationCall): AiAccessCaller? {
        val settings = AiAccess.settings()
        call.request.headers[HttpHeaders.Origin]?.let { origin ->
            if (settings.path("allowedOrigins").none { it.asString() == origin }) throw SecurityException()
        }
        val authorization = call.request.headers[HttpHeaders.Authorization].orEmpty()
        if (!authorization.startsWith("Bearer ", ignoreCase = true)) return null
        val token = authorization.substringAfter(' ')
        if (token.length !in 32..4096) return null
        val clients = settings.path("clients")
        require(clients.isArray) { "请配置接入客户端" }
        require(
            clients.iterator().asSequence().map { it.path("id").asString() }.distinct().count() == clients.size()
        ) { "客户端ID不能重复" }
        val client = clients.singleOrNull {
            val expected = it.path("token").asString("")
            expected.length >= 32 && MessageDigest.isEqual(hash(expected), hash(token))
        } ?: return null
        return AiAccessClients.caller(client)
    }

    private fun hash(value: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
}
