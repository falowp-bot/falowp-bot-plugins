package com.blr19c.falowp.bot.plugins.bili.api.auth

import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliErrorKind
import io.ktor.http.*
import io.ktor.util.date.GMTDate
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * 公开查询只使用设备标识,并发请求不会切换或覆盖登录会话
 */
internal class GuestRequest : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<GuestRequest>
}

/**
 * 按域名、路径和过期时间管理Cookie
 */
internal class BiliCookies(private val store: BiliSessionStore) {

    private val credentials = setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid")

    private val deviceCookies = setOf("buvid3", "buvid4")

    suspend fun snapshot(): BiliSession {
        val session = store.load()
        if (currentCoroutineContext()[GuestRequest] == null) return session
        return BiliSession(session.cookies.filter { it.name in deviceCookies })
    }

    suspend fun tokens(refresh: String, pending: String = "") {
        store.update { BiliSession(it.cookies, refresh, pending) }
    }

    suspend fun replace(session: BiliSession) = store.save(session)

    suspend fun ticket(ticket: BiliWebTicket) {
        store.update { BiliSession(it.cookies, it.refreshToken, it.pendingRefreshToken, ticket) }
    }

    /**
     * 一次响应的Cookie和登录令牌在同一个事务中提交
     */
    suspend fun save(url: Url, cookies: List<Cookie>, refresh: String? = null, pending: String = "") {
        if (cookies.isEmpty() && refresh == null) return
        val now = System.currentTimeMillis()
        val guest = currentCoroutineContext()[GuestRequest] != null
        check(!guest || refresh == null) { "访客请求不能更新登录状态" }
        val received = cookies.filter { !guest || it.name in deviceCookies }.mapNotNull { parse(url, it, now) }
        if (received.isEmpty() && refresh == null) return
        if (refresh != null) {
            for (name in listOf("SESSDATA", "bili_jct")) {
                if (received.none {
                        it.name == name && it.value.isNotBlank() && (it.expiresAt ?: Long.MAX_VALUE) > now
                    }) {
                    throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
                }
            }
        }
        store.update { previous ->
            val updated = previous.cookies.filterTo(mutableListOf()) {
                (it.expiresAt ?: Long.MAX_VALUE) > now && (refresh == null || it.name !in credentials)
            }
            for (cookie in received) {
                updated.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if ((cookie.expiresAt ?: Long.MAX_VALUE) > now) updated.add(cookie)
            }
            if (refresh != null) BiliSession(updated, refresh, pending)
            else BiliSession(updated, previous.refreshToken, previous.pendingRefreshToken, previous.webTicket)
        }
    }

    private fun parse(requestUrl: Url, cookie: Cookie, now: Long): BiliCookie? {
        val host = requestUrl.host.lowercase()
        val domain = cookie.domain?.trimStart('.')?.lowercase() ?: host
        if (domain != host && (domain != "bilibili.com" || !host.endsWith(".bilibili.com"))) return null
        if (cookie.name.isBlank()) return null
        val path = cookie.path?.takeIf { it.startsWith('/') }
            ?: requestUrl.encodedPath.substringBeforeLast('/', "").ifEmpty { "/" }
        val expires = cookie.maxAge?.let { now + it.toLong() * 1000 } ?: cookie.expires?.timestamp
        return BiliCookie(
            cookie.name,
            cookie.value,
            domain,
            path,
            cookie.secure,
            cookie.httpOnly,
            cookie.domain == null,
            expires
        )
    }

    suspend fun header(url: Url): String? =
        get(url).takeIf { it.isNotEmpty() }?.joinToString("; ", transform = ::renderCookieHeader)

    suspend fun get(requestUrl: Url): List<Cookie> = run {
        val now = System.currentTimeMillis()
        val host = requestUrl.host.lowercase()
        val requestPath = requestUrl.encodedPath.ifEmpty { "/" }
        snapshot().cookies.filter {
            (host == it.domain || !it.hostOnly && host.endsWith(".${it.domain}")) &&
                    (requestPath == it.path || requestPath.startsWith(it.path.trimEnd('/') + "/")) &&
                    (!it.secure || requestUrl.protocol == URLProtocol.HTTPS || requestUrl.protocol == URLProtocol.WSS) &&
                    (it.expiresAt ?: Long.MAX_VALUE) > now
        }.sortedByDescending { it.path.length }.map {
            Cookie(
                it.name,
                it.value,
                encoding = CookieEncoding.RAW,
                domain = it.domain,
                path = it.path,
                secure = it.secure,
                httpOnly = it.httpOnly,
                expires = it.expiresAt?.let(::GMTDate)
            )
        }
    }
}
