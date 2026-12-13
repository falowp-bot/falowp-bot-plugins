package com.blr19c.falowp.bot.plugins.bili.api.auth

import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException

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

/**
 * 登录状态变化,网络故障不等同于退出登录
 */
sealed interface SessionEvent {
    data class Active(val account: LoginStatus) : SessionEvent
    data class Refreshed(val account: LoginStatus) : SessionEvent
    data object Expired : SessionEvent
    data class Failed(val error: BiliApiException) : SessionEvent
}
