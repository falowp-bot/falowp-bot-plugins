package com.blr19c.falowp.bot.plugins.bili.api.client

/**
 * 可供调用方区分的接口错误
 */
enum class BiliErrorKind {
    NETWORK, TIMEOUT, AUTHENTICATION, FORBIDDEN, RATE_LIMIT, RISK_CONTROL, NOT_FOUND, SERVER, INVALID_RESPONSE, BUSINESS
}

/**
 * 接口异常,不携带Cookie、请求原文或服务端回显
 */
class BiliApiException(val kind: BiliErrorKind, val code: Int? = null, val status: Int? = null) :
    RuntimeException("B站接口失败:$kind code=$code status=$status") {
    /**
     * 未收到明确的业务结果,写操作不能据此判定失败
     */
    internal val uncertain: Boolean
        get() = when (kind) {
            BiliErrorKind.NETWORK, BiliErrorKind.TIMEOUT, BiliErrorKind.SERVER, BiliErrorKind.INVALID_RESPONSE -> true
            else -> false
        }
}
