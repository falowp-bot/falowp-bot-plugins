package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.system.json.Json
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*

internal data class LiguangProfile(val subject: String, val name: String)

/**
 * 固定璃光授权服务，回调地址由所有者配置时的站点确定
 */
internal object LiguangOAuth {
    private const val BASE = "https://devops.blr19c.com/oauth2"
    private val http by lazy {
        HttpClient(CIO) {
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 5000
                requestTimeoutMillis = 10000
            }
        }
    }

    fun authorize(app: OAuthApp, state: String, verifier: String) = URLBuilder("$BASE/authorize").apply {
        parameters.append("client_id", app.clientId)
        parameters.append("redirect_uri", app.origin + "/qq-native/")
        parameters.append("response_type", "code")
        parameters.append("scope", "profile")
        parameters.append("state", state)
        parameters.append("code_challenge", digest(verifier).base64Url())
        parameters.append("code_challenge_method", "S256")
    }.buildString()

    /**
     * 只用用户资料中的稳定标识校验白名单，访问令牌不持久化、不返回浏览器
     */
    suspend fun profile(app: OAuthApp, code: String, verifier: String): LiguangProfile {
        val token = http.submitForm("$BASE/token", parameters {
            append("grant_type", "authorization_code")
            append("code", code)
            append("redirect_uri", app.origin + "/qq-native/")
            append("code_verifier", verifier)
        }) { basicAuth(app.clientId, app.secret) }
        if (!token.status.isSuccess()) throw SecurityException()
        val accessToken = Json.readJsonNode(token.bodyAsText()).path("access_token").asString("")
        if (accessToken.isBlank()) throw SecurityException()
        val profile = http.get("$BASE/userinfo") { bearerAuth(accessToken) }
        if (!profile.status.isSuccess()) throw SecurityException()
        val user = Json.readJsonNode(profile.bodyAsText())
        val sub = user.path("sub")
        if (!sub.isString || sub.asString().isBlank() || sub.asString().length > 128) throw SecurityException()
        val name = user.path("nickname").asString("").trim().take(40).ifBlank { "璃光账号" }
        return LiguangProfile(sub.asString(), name)
    }
}
