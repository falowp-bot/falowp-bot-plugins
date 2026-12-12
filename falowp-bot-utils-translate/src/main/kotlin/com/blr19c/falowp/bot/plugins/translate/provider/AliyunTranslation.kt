package com.blr19c.falowp.bot.plugins.translate.provider

import com.blr19c.falowp.bot.plugins.translate.TranslationFailureKind
import com.blr19c.falowp.bot.plugins.translate.TranslationRequest
import com.blr19c.falowp.bot.plugins.translate.TranslationSourceConfig
import io.ktor.http.*
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.*
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 阿里云通用翻译
 * 使用ACS3-HMAC-SHA256签名
 *
 * @see <a href="https://help.aliyun.com/zh/sdk/product-overview/v3-request-structure-and-signature">签名文档</a>
 */
internal class AliyunTranslation(private val config: TranslationSourceConfig, private val http: TranslationHttp) :
    TranslationBackend {
    /**
     * 签名并调用翻译接口
     */
    override suspend fun translate(request: TranslationRequest): BackendResult {
        val body = listOf(
            "FormatType" to "text", "Scene" to "general", "SourceText" to request.text,
            "SourceLanguage" to providerLanguage(request.sourceLanguage, config.provider),
            "TargetLanguage" to providerLanguage(request.targetLanguage, config.provider)
        ).formUrlEncode()
        val uri = URI(config.endpoint)
        val payloadHash = hash(body)
        val headers = sortedMapOf(
            "host" to uri.rawAuthority,
            "x-acs-action" to "TranslateGeneral", "x-acs-version" to "2018-10-12",
            "x-acs-date" to Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
            "x-acs-signature-nonce" to UUID.randomUUID().toString(), "x-acs-content-sha256" to payloadHash,
        )
        if (config.securityToken.isNotBlank()) headers["x-acs-security-token"] = config.securityToken
        val signedHeaders = headers.keys.joinToString(";")
        val canonicalHeaders = headers.entries.joinToString("") { [key, value] ->
            "$key:${value.trim()}\n"
        }
        val canonicalRequest = "POST\n${uri.rawPath.ifEmpty { "/" }}\n\n$canonicalHeaders\n$signedHeaders\n$payloadHash"
        val mac = Mac.getInstance("HmacSHA256")
            .apply { init(SecretKeySpec(config.secret.toByteArray(Charsets.UTF_8), "HmacSHA256")) }
        val signature = HexFormat.of()
            .formatHex(mac.doFinal(("ACS3-HMAC-SHA256\n" + hash(canonicalRequest)).toByteArray(Charsets.UTF_8)))
        headers["Authorization"] =
            "ACS3-HMAC-SHA256 Credential=${config.key},SignedHeaders=$signedHeaders,Signature=$signature"
        val response = http.post(config.endpoint, body, ContentType.Application.FormUrlEncoded, headers)
        val code = response.body.path("Code").asString("")
        if (code.isNotEmpty() && code != "200") response.fail(
            when {
                code == "10001" -> TranslationFailureKind.TIMEOUT
                code in setOf(
                    "10002",
                    "10012",
                    "19999"
                ) || code.startsWith("InternalError") -> TranslationFailureKind.UNAVAILABLE

                code.startsWith("Throttling") -> TranslationFailureKind.RATE_LIMIT
                code in setOf("10013", "QuotaExceeded", "InsufficientBalance") -> TranslationFailureKind.QUOTA
                code in setOf(
                    "10010",
                    "10011"
                ) || code.startsWith("InvalidAccessKeyId") || code.startsWith("Signature") ||
                        code.startsWith("Forbidden") || code.startsWith("InvalidSecurityToken") -> TranslationFailureKind.AUTHENTICATION

                code == "10005" -> TranslationFailureKind.UNSUPPORTED_LANGUAGE
                else -> httpFailure(response.status).takeUnless { response.status in 200..299 }
                    ?: TranslationFailureKind.INVALID_REQUEST
            }, code)
        response.checkStatus()
        return BackendResult(
            response.body.path("Data").path("Translated").requiredText(),
            detectedLanguage(response.body.path("Data").path("DetectedLanguage").asString(""))
        )
    }

    /**
     * 计算SHA-256摘要
     */
    private fun hash(value: String): String = HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    )
}
