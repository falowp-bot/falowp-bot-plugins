package com.blr19c.falowp.bot.plugins.translate.capability

import com.blr19c.falowp.bot.plugins.translate.Translate
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationResult
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceStatus
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam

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
        @CapabilityParam("目标语言代码,例如zh-Hans、en、ja") targetLanguage: String,
        @CapabilityParam("源语言代码,默认自动识别") sourceLanguage: String = "auto",
        @CapabilityParam("translate.sources返回的来源ID,默认按配置路由") sourceId: String? = null
    ): TranslationResult = Translate.translate(TranslationRequest(text, targetLanguage, sourceLanguage, sourceId))

    @Capability(id = "translate.sources", name = "查询翻译来源", desc = "查询可用状态、最近失败类型和剩余冷却时间", readOnly = true)
    fun translationSources(): List<TranslationSourceStatus> = Translate.sources()
}
