package com.blr19c.falowp.bot.plugins.bili.api.auth

/**
 * 登录会话,不生成包含凭证的toString
 */
class BiliSession(
    val cookies: List<BiliCookie> = emptyList(),
    val refreshToken: String = "",
    val pendingRefreshToken: String = "",
    val webTicket: BiliWebTicket? = null,
)

/**
 * 带作用域和有效期的Cookie
 */
class BiliCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val secure: Boolean = false,
    val httpOnly: Boolean = false,
    val hostOnly: Boolean = false,
    val expiresAt: Long? = null,
)


/**
 * 网页票据和绝对过期时间,与会话一同持久化
 */
class BiliWebTicket(val value: String, val expiresAt: Long)
