package com.blr19c.falowp.bot.plugins.translate.capability

import com.blr19c.falowp.bot.plugins.translate.Translate
import com.blr19c.falowp.bot.plugins.translate.TranslationException
import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationResult
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceStatus
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityException
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason

/**
 * 复用翻译工具的来源选择、限流和重试策略
 */
@CapabilityCategory("翻译")
abstract class TranslateCapabilities {
    @Capability(
        id = "translate.text", name = "翻译文本",
        desc = "返回译文、语言、实际来源和尝试次数。指定来源后不跨来源重试", readOnly = true
    )
    suspend fun translateText(
        @CapabilityParam("待翻译的文本") text: String,
        @CapabilityParam("目标语言代码，例如 zh-Hans、en、ja") targetLanguage: String,
        @CapabilityParam("源语言代码，默认自动识别") sourceLanguage: String = "auto",
        @CapabilityParam("translate.sources 返回的来源 ID，默认按配置路由") sourceId: String? = null
    ): TranslationResult = try {
        Translate.translate(TranslationRequest(text, targetLanguage, sourceLanguage, sourceId))
    } catch (ex: TranslationException) {
        val reason = when (ex.kind) {
            TranslationFailureKind.NETWORK -> Reason.NETWORK
            TranslationFailureKind.TIMEOUT -> Reason.SERVICE_TIMEOUT
            TranslationFailureKind.RATE_LIMIT -> Reason.RATE_LIMIT
            TranslationFailureKind.QUOTA -> Reason.QUOTA
            TranslationFailureKind.AUTHENTICATION -> Reason.AUTHENTICATION
            TranslationFailureKind.UNAVAILABLE, TranslationFailureKind.NO_SOURCE -> Reason.UNAVAILABLE
            TranslationFailureKind.INVALID_REQUEST, TranslationFailureKind.UNSUPPORTED_LANGUAGE -> Reason.INVALID_INPUT
            TranslationFailureKind.INVALID_RESPONSE -> Reason.INVALID_RESPONSE
        }
        val last = ex.failures.lastOrNull()?.takeIf { it.kind == ex.kind }
        throw CapabilityException(reason, last?.code?.toLongOrNull())
    }

    @Capability(id = "translate.sources", name = "查询翻译来源", desc = "查询可用状态、最近失败类型和剩余冷却时间", readOnly = true)
    fun translationSources(): List<TranslationSourceStatus> = Translate.sources()
}
