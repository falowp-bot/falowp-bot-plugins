package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceConfig
import com.blr19c.falowp.bot.system.json.Json
import java.util.*

/**
 * 微软翻译
 *
 * @see <a href="https://learn.microsoft.com/azure/ai-services/translator/text-translation/reference/v3/translate">接口文档</a>
 */
internal class MicrosoftTranslation(private val config: TranslationSourceConfig, private val http: TranslationHttp) :
    TranslationBackend {
    /**
     * 调用翻译接口
     */
    override suspend fun translate(request: TranslationRequest): BackendResult {
        val headers =
            mutableMapOf("Ocp-Apim-Subscription-Key" to config.key, "X-ClientTraceId" to UUID.randomUUID().toString())
        if (config.region.isNotBlank()) headers["Ocp-Apim-Subscription-Region"] = config.region
        val parameters = mutableMapOf("api-version" to "3.0", "to" to request.targetLanguage, "textType" to "plain")
        if (request.sourceLanguage != "auto") parameters["from"] = request.sourceLanguage
        val response = http.post(
            config.endpoint, Json.objectMapper().writeValueAsString(listOf(mapOf("Text" to request.text))),
            headers = headers, parameters = parameters
        )
        val error = response.body.path("error")
        if (!error.isMissingNode) {
            val code = error.path("code").asString()
            response.fail(
                when (code) {
                    "403001" -> TranslationFailureKind.QUOTA
                    "400035", "400036" -> TranslationFailureKind.UNSUPPORTED_LANGUAGE
                    else -> httpFailure(response.status)
                }, code
            )
        }
        response.checkStatus()
        if (!response.body.isArray || response.body.size() != 1) response.fail(TranslationFailureKind.INVALID_RESPONSE)
        val item = response.body.path(0)
        val translations = item.path("translations")
        if (!translations.isArray || translations.size() != 1) response.fail(TranslationFailureKind.INVALID_RESPONSE)
        return BackendResult(
            translations.path(0).path("text").requiredText(),
            detectedLanguage(item.path("detectedLanguage").path("language").asString(""))
        )
    }
}
