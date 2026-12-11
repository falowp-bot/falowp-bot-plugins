package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceConfig
import com.blr19c.falowp.bot.system.json.Json
import org.jsoup.parser.Parser

/**
 * Google翻译
 *
 * @see <a href="https://cloud.google.com/translate/docs/reference/rest/v2/translate">接口文档</a>
 */
internal class GoogleTranslation(private val config: TranslationSourceConfig, private val http: TranslationHttp) :
    TranslationBackend {
    /**
     * 调用翻译接口
     */
    override suspend fun translate(request: TranslationRequest): BackendResult {
        val payload = mutableMapOf(
            "q" to listOf(request.text),
            "target" to providerLanguage(request.targetLanguage, config.provider), "format" to "text", "model" to "nmt"
        )
        if (request.sourceLanguage != "auto") payload["source"] =
            providerLanguage(request.sourceLanguage, config.provider)
        val response = http.post(
            config.endpoint, Json.objectMapper().writeValueAsString(payload),
            headers = mapOf("X-Goog-Api-Key" to config.key)
        )
        val error = response.body.path("error")
        if (!error.isMissingNode) {
            val reasons = error.path("errors").toList().map { it.path("reason").asString("") }
            val kind = when {
                reasons.any {
                    it in setOf(
                        "dailyLimitExceeded",
                        "quotaExceeded",
                        "dailyLimitExceededUnreg"
                    )
                } -> TranslationFailureKind.QUOTA

                reasons.any {
                    it in setOf(
                        "userRateLimitExceeded",
                        "rateLimitExceeded"
                    )
                } -> TranslationFailureKind.RATE_LIMIT

                else -> httpFailure(response.status)
            }
            response.fail(kind, reasons.firstOrNull() ?: error.path("status").asString(""))
        }
        response.checkStatus()
        val entries = response.body.path("data").path("translations")
        if (!entries.isArray || entries.size() != 1) response.fail(TranslationFailureKind.INVALID_RESPONSE)
        val item = entries.path(0)
        return BackendResult(
            Parser.unescapeEntities(item.path("translatedText").requiredText(), false),
            detectedLanguage(item.path("detectedSourceLanguage").asString(""))
        )
    }
}
