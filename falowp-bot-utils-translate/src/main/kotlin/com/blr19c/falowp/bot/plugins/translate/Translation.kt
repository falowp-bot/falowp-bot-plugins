package com.blr19c.falowp.bot.plugins.translate

import java.util.*

/**
 * 翻译来源类型
 */
enum class TranslationProvider {
    MICROSOFT,
    BAIDU,
    ALIYUN,
    GOOGLE,
}

/**
 * 翻译路由策略
 * PRIORITY按配置顺序选择,ROUND_ROBIN轮换首选来源
 */
enum class TranslationRouting {
    PRIORITY,
    ROUND_ROBIN,
}

/**
 * 翻译请求
 * 语言代码使用en、zh-Hans等标准形式,仅源语言允许auto
 * 指定sourceId时不跨来源切换
 */
data class TranslationRequest(
    val text: String,
    val targetLanguage: String,
    val sourceLanguage: String = "auto",
    val sourceId: String? = null,
)

/**
 * 翻译结果
 * 空白文本或同语种不请求来源,sourceId为null且attempts为0
 */
data class TranslationResult(
    val text: String,
    val sourceLanguage: String?,
    val targetLanguage: String,
    val sourceId: String?,
    val provider: TranslationProvider?,
    val attempts: Int,
)

/**
 * 翻译失败类型
 */
enum class TranslationFailureKind {
    NETWORK,
    TIMEOUT,
    RATE_LIMIT,
    QUOTA,
    AUTHENTICATION,
    UNAVAILABLE,
    INVALID_REQUEST,
    UNSUPPORTED_LANGUAGE,
    INVALID_RESPONSE,
    NO_SOURCE,
}

/**
 * 来源失败记录
 * 不包含原文、凭证或原始响应
 */
data class TranslationFailure(val sourceId: String, val kind: TranslationFailureKind, val code: String?)

/**
 * 翻译异常
 * 保留失败类型和来源记录供调用方处理
 */
@Suppress("CanBeParameter")
class TranslationException(
    val kind: TranslationFailureKind,
    val failures: List<TranslationFailure> = emptyList(),
) : RuntimeException(
    "翻译失败:$kind" + failures.joinToString(
        prefix = " [",
        postfix = "]"
    ) { [sourceId, kind] -> "$sourceId:$kind" })

/**
 * 来源运行状态
 * 认证错误需修正配置并重新加载
 */
data class TranslationSourceStatus(
    val id: String,
    val provider: TranslationProvider,
    val available: Boolean,
    val lastFailure: TranslationFailureKind?,
    val cooldownMillis: Long,
)

/**
 * 校验并统一语言代码
 */
internal fun normalizeLanguage(value: String): String {
    val code = value.trim().replace('_', '-').lowercase(Locale.ROOT)
    require(code.matches(Regex("[a-z]{2,8}(-[a-z0-9]{2,8})*"))) { "语言代码格式无效" }
    return when (code) {
        "zh", "zh-cn", "zh-sg", "zh-hans" -> "zh-Hans"
        "zh-tw", "zh-hk", "zh-mo", "zh-hant" -> "zh-Hant"
        else -> code
    }
}
