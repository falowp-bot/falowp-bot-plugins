package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationProvider
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceConfig
import com.blr19c.falowp.bot.plugins.translate.normalizeLanguage

/**
 * 来源翻译结果
 */
internal data class BackendResult(val text: String, val detectedLanguage: String? = null)

/**
 * 翻译来源接口
 */
internal interface TranslationBackend {
    suspend fun translate(request: TranslationRequest): BackendResult
}

/**
 * 创建翻译来源
 */
internal fun createBackend(config: TranslationSourceConfig, http: TranslationHttp): TranslationBackend =
    when (config.provider) {
        TranslationProvider.MICROSOFT -> MicrosoftTranslation(config, http)
        TranslationProvider.BAIDU -> BaiduTranslation(config, http)
        TranslationProvider.ALIYUN -> AliyunTranslation(config, http)
        TranslationProvider.GOOGLE -> GoogleTranslation(config, http)
    }

/**
 * 转换为来源使用的语言代码
 */
internal fun providerLanguage(code: String, provider: TranslationProvider): String = when (provider) {
    TranslationProvider.MICROSOFT -> code
    TranslationProvider.GOOGLE -> when (code) {
        "zh-Hans" -> "zh-CN"
        "zh-Hant" -> "zh-TW"
        else -> code
    }

    TranslationProvider.ALIYUN -> when (code) {
        "zh-Hans" -> "zh"
        "zh-Hant" -> "zh-tw"
        else -> code
    }

    TranslationProvider.BAIDU -> when (code) {
        "zh-Hans" -> "zh"
        "zh-Hant" -> "cht"
        "ja" -> "jp"
        "ko" -> "kor"
        "fr" -> "fra"
        "es" -> "spa"
        "ar" -> "ara"
        "vi" -> "vie"
        "sv" -> "swe"
        "fi" -> "fin"
        "ro" -> "rom"
        "sl" -> "slo"
        else -> code
    }
}

/**
 * 转换来源识别的语言代码
 */
internal fun detectedLanguage(code: String?): String? = code?.takeIf { it.isNotBlank() }?.let {
    val mapped = when (it) {
        "cht" -> "zh-Hant"
        "jp" -> "ja"
        "kor" -> "ko"
        "fra" -> "fr"
        "spa" -> "es"
        "ara" -> "ar"
        "vie" -> "vi"
        "swe" -> "sv"
        "fin" -> "fi"
        "rom" -> "ro"
        "slo" -> "sl"
        else -> it
    }
    try {
        normalizeLanguage(mapped)
    } catch (_: IllegalArgumentException) {
        null
    }
}
