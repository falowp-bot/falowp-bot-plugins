@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.auth

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import io.ktor.http.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.jsoup.Jsoup
import java.security.KeyFactory
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.HexFormat
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import kotlin.time.Duration.Companion.milliseconds

/**
 * 登录与会话管理,轮询和续期均由调用方显式触发
 */
class AuthApi internal constructor(
    private val http: BiliHttp,
    private val cookies: BiliCookies,
    private val signer: WbiSigner
) {
    private val sessionMutex = Mutex()

    /**
     * 生成登录二维码,由调用方展示URL
     */
    suspend fun createQrCode(): LoginQrCode {
        val data = http.json(http.config.passportBase, "/x/passport-login/web/qrcode/generate")
        return LoginQrCode(data.requiredText("url"), data.requiredText("qrcode_key"))
    }

    /**
     * 查询扫码状态,登录成功后保存刷新令牌
     */
    suspend fun pollQrCode(key: String): LoginState = sessionMutex.withLock {
        require(key.isNotBlank())
        val path = "/x/passport-login/web/qrcode/poll"
        val [data, received] = http.login(path, mapOf("qrcode_key" to key))
        when (data.requiredInt("code")) {
            86101 -> LoginState.WAITING_SCAN
            86090 -> LoginState.WAITING_CONFIRM
            86038 -> LoginState.EXPIRED
            0 -> {
                cookies.save(Url(http.config.passportBase + path), received, data.requiredText("refresh_token"))
                signer.invalidate()
                LoginState.SUCCESS
            }

            else -> throw BiliApiException(BiliErrorKind.BUSINESS, data.path("code").asInt(-1))
        }
    }

    /**
     * 在有效期内等待扫码确认,协程取消会停止轮询
     */
    suspend fun awaitLogin(key: String, timeoutMillis: Long = 180_000): LoginState {
        require(timeoutMillis in 1000..300_000)
        return withTimeout(timeoutMillis.milliseconds) {
            var state: LoginState
            do {
                delay(3000.milliseconds)
                state = pollQrCode(key)
            } while (state == LoginState.WAITING_SCAN || state == LoginState.WAITING_CONFIRM)
            state
        }
    }

    /**
     * 查询登录状态
     */
    suspend fun status(): LoginStatus {
        val data = http.json(http.config.apiBase, "/x/web-interface/nav", allowCodes = setOf(-101))
        val logged = data.path("isLogin").asBoolean(false)
        return LoginStatus(
            logged,
            data.path("mid").asString("").takeIf { logged },
            data.path("uname").asString("").takeIf { logged })
    }

    /**
     * 收集期间定期检查会话并自动续期,取消收集立即停止,网络异常单独通知
     */
    fun maintain(intervalMillis: Long = 30 * 60_000L): Flow<SessionEvent> = flow {
        require(intervalMillis >= 1000)
        var previous: LoginStatus? = null
        while (true) {
            val event = try {
                val current = status()
                val refreshed = current.loggedIn && session().refreshToken.isNotBlank() && refreshIfNeeded()
                val changed = when {
                    !current.loggedIn && previous?.loggedIn != false -> SessionEvent.Expired
                    refreshed -> SessionEvent.Refreshed(current)
                    current.loggedIn && current != previous -> SessionEvent.Active(current)
                    else -> null
                }
                previous = current
                changed
            } catch (ex: BiliApiException) {
                if (ex.code == -101) {
                    val notify = previous?.loggedIn != false
                    previous = LoginStatus(false, null, null)
                    if (notify) SessionEvent.Expired else null
                } else SessionEvent.Failed(ex)
            }
            if (event != null) emit(event)
            delay(intervalMillis.milliseconds)
        }
    }

    /**
     * 导出当前会话,包含凭证,仅用于调用方持久化
     */
    suspend fun session(): BiliSession = cookies.snapshot()

    /**
     * 导入会话并持久化,替换当前sessionId对应的全部凭证
     */
    suspend fun importSession(session: BiliSession) = sessionMutex.withLock {
        require(session.cookies.all { cookie ->
            cookie.name.isNotBlank() && cookie.name.none { it.isWhitespace() || it in "=;" } &&
                    cookie.value.none { it.isISOControl() || it == ';' } &&
                    cookie.domain.isNotBlank() && cookie.path.startsWith('/')
        }) { "Cookie格式无效" }
        cookies.replace(session)
        signer.invalidate()
    }

    /**
     * 清除本地持久化会话,不向平台注销其他设备
     */
    suspend fun clearSession() = sessionMutex.withLock {
        cookies.replace(BiliSession())
        signer.invalidate()
    }

    /**
     * 获取有效Cookie供页面渲染使用
     */
    suspend fun browserCookies(): List<Cookie> = cookies.get(Url(http.config.webBase + "/"))

    /**
     * 初始化设备标识,保留服务端下发的buvid3和buvid4
     */
    suspend fun ensureDevice() = sessionMutex.withLock {
        val url = Url(http.config.apiBase)
        val names = cookies.get(url).filter { it.value.isNotBlank() }.map { it.name }
        val missing = mapOf("b_3" to "buvid3", "b_4" to "buvid4").filterValues { it !in names }
        if (missing.isEmpty()) return@withLock
        val data = http.json(http.config.apiBase, "/x/frontend/finger/spi")
        val domain = if (url.host.endsWith(".bilibili.com")) ".bilibili.com" else url.host
        cookies.save(url, missing.map { [field, name] ->
            Cookie(name, data.requiredText(field), domain = domain, path = "/")
        })
    }

    /**
     * 检查并刷新Cookie,保留未确认的旧令牌供失败后继续确认
     */
    suspend fun refreshIfNeeded(): Boolean = sessionMutex.withLock {
        var saved = cookies.snapshot()
        if (saved.pendingRefreshToken.isNotEmpty()) {
            confirmRefresh(saved.pendingRefreshToken)
            cookies.tokens(saved.refreshToken)
            saved = cookies.snapshot()
        }
        val csrf = csrf()
        val info = http.json(http.config.passportBase, "/x/passport-login/web/cookie/info", mapOf("csrf" to csrf))
        if (!info.path("refresh").asBoolean(false)) return@withLock false
        if (saved.refreshToken.isBlank()) throw BiliApiException(BiliErrorKind.AUTHENTICATION)
        val timestamp = info.path("timestamp")
        if (!timestamp.isIntegralNumber || !timestamp.canConvertToLong() || timestamp.asLong() <= 0) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
        val path = correspondPath(timestamp.asLong())
        val html = http.request(http.config.webBase, "/correspond/1/$path")
        val refreshCsrf = Jsoup.parse(html).selectFirst("#1-name")?.text()?.takeIf { it.isNotBlank() }
            ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val refreshPath = "/x/passport-login/web/cookie/refresh"
        val [data, received] = http.login(
            refreshPath, form = mapOf(
                "csrf" to csrf,
                "refresh_csrf" to refreshCsrf,
                "source" to "main_web",
                "refresh_token" to saved.refreshToken
            )
        )
        val token = data.requiredText("refresh_token")
        cookies.save(Url(http.config.passportBase + refreshPath), received, token, saved.refreshToken)
        signer.invalidate()
        confirmRefresh(saved.refreshToken)
        cookies.tokens(token)
        true
    }

    private suspend fun csrf(): String = cookies.get(Url(http.config.passportBase + "/"))
        .firstOrNull { it.name == "bili_jct" }?.value ?: throw BiliApiException(BiliErrorKind.AUTHENTICATION)

    private suspend fun confirmRefresh(token: String) {
        http.json(
            http.config.passportBase,
            "/x/passport-login/web/confirm/refresh",
            form = mapOf("csrf" to csrf(), "refresh_token" to token)
        )
    }

    /**
     * 生成网页票据,按接口返回的有效期缓存
     */
    suspend fun webTicket(): String = sessionMutex.withLock {
        cookies.snapshot().webTicket?.takeIf { System.currentTimeMillis() < it.expiresAt }
            ?.let { return@withLock it.value }
        val timestamp = (System.currentTimeMillis() / 1000).toString()
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec("XgwSnGZ1p".toByteArray(), "HmacSHA256")) }
        val signature = HexFormat.of().formatHex(mac.doFinal("ts$timestamp".toByteArray()))
        val data = http.json(
            http.config.apiBase, "/bapis/bilibili.api.ticket.v1.Ticket/GenWebTicket", form = mapOf(
                "key_id" to "ec02", "hexsign" to signature, "context[ts]" to timestamp, "csrf" to ""
            )
        )
        val ticket = data.requiredText("ticket")
        val ticketExpires =
            System.currentTimeMillis() + data.path("ttl").asLong(3600).coerceIn(60, 259200) * 1000 - 30_000
        cookies.ticket(BiliWebTicket(ticket, ticketExpires))
        ticket
    }

    private fun correspondPath(timestamp: Long): String {
        val encoded =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDLgd2OAkcGVtoE3ThUREbio0EgUc/prcajMKXvkCKFCWhJYJcLkcM2DKKcSeFpD/j6Boy538YXnR6VhcuUJOhH2x71nzPjfdTcqMz7djHum0qSZA0AyCBDABUqCrfNgCiJ00Ra7GmRj+YCK1NJEuewlb40JNrRuoEUXpabUzGB8QIDAQAB"
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(encoded)))
        val cipher = Cipher.getInstance("RSA/ECB/OAEPPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            key,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)
        )
        return HexFormat.of().formatHex(cipher.doFinal("refresh_$timestamp".toByteArray()))
    }
}
