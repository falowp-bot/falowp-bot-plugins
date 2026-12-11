package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceConfig
import io.ktor.http.*
import java.security.MessageDigest
import java.util.*

/**
 * 百度翻译
 *
 * @see <a href="https://fanyi-api.baidu.com/doc/21">接口文档</a>
 */
internal class BaiduTranslation(private val config: TranslationSourceConfig, private val http: TranslationHttp) :
    TranslationBackend {
    /**
     * 调用翻译接口
     */
    override suspend fun translate(request: TranslationRequest): BackendResult {
        val salt = UUID.randomUUID().toString()
        //按百度协议计算MD5(APP ID + 原文 + salt + secret)
        val sign = HexFormat.of().formatHex(
            MessageDigest.getInstance("MD5")
                .digest((config.key + request.text + salt + config.secret).toByteArray(Charsets.UTF_8))
        )
        val form = listOf(
            "q" to request.text,
            "from" to providerLanguage(request.sourceLanguage, config.provider),
            "to" to providerLanguage(request.targetLanguage, config.provider),
            "appid" to config.key,
            "salt" to salt,
            "sign" to sign
        )
        val response = http.post(config.endpoint, form.formUrlEncode(), ContentType.Application.FormUrlEncoded)
        val code = response.body.path("error_code").asString("")
        if (code.isNotEmpty() && code != "52000") response.fail(
            when (code) {
                "52001" -> TranslationFailureKind.TIMEOUT
                "52002" -> TranslationFailureKind.UNAVAILABLE
                "54003", "54005" -> TranslationFailureKind.RATE_LIMIT
                "54004" -> TranslationFailureKind.QUOTA
                "52003", "54001", "58000", "58002", "58003", "90107" -> TranslationFailureKind.AUTHENTICATION
                "58001" -> TranslationFailureKind.UNSUPPORTED_LANGUAGE
                else -> TranslationFailureKind.INVALID_REQUEST
            }, code
        )
        response.checkStatus()
        val entries = response.body.path("trans_result")
        if (!entries.isArray || entries.isEmpty) response.fail(TranslationFailureKind.INVALID_RESPONSE)
        return BackendResult(
            entries.joinToString("\n") { it.path("dst").requiredText() },
            detectedLanguage(response.body.path("from").asString(""))
        )
    }
}
