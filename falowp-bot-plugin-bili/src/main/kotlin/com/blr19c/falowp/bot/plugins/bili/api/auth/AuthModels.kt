package com.blr19c.falowp.bot.plugins.bili.api.auth

/**
 * 二维码登录凭据,避免在日志中输出key
 */
class LoginQrCode(val url: String, val key: String)

/**
 * 二维码登录进度
 */
enum class LoginState { WAITING_SCAN, WAITING_CONFIRM, EXPIRED, SUCCESS }

/**
 * 账号登录状态
 */
data class LoginStatus(val loggedIn: Boolean, val uid: String?, val name: String?)
