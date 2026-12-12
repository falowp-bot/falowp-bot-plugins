package com.blr19c.falowp.bot.plugins.bili.api.client

import com.blr19c.falowp.bot.plugins.bili.api.auth.AuthApi
import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliCookies
import com.blr19c.falowp.bot.plugins.bili.api.auth.WbiSigner
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import tools.jackson.databind.JsonNode

/**
 * 内置和扩展接口共用的执行器,集中处理签名、鉴权和响应转换
 */
internal class BiliRequestExecutor(
    val http: BiliHttp,
    private val cookies: BiliCookies,
    private val signer: WbiSigner,
    private val auth: AuthApi
) : BiliApiTransport {
    override suspend fun <T> execute(
        endpoint: BiliEndpoint<T>, parameters: Map<String, String>, form: Map<String, String>, body: Any?
    ): T {
        val base = endpoint.baseUrl?.trimEnd('/') ?: when (endpoint.service) {
            BiliService.API -> http.config.apiBase
            BiliService.LIVE -> http.config.liveBase
            BiliService.PASSPORT -> http.config.passportBase
            BiliService.SUGGEST -> http.config.suggestBase
            BiliService.DYNAMIC -> http.config.dynamicBase
            BiliService.WEB -> http.config.webBase
        }
        require(endpoint.method == BiliMethod.POST || form.isEmpty() && body == null) { "GET不能带正文" }
        require(endpoint.bodyFormat != BiliBodyFormat.FORM || body == null) { "表单接口不能带JSON正文" }
        require(endpoint.bodyFormat != BiliBodyFormat.JSON || form.isEmpty()) { "JSON接口不能带表单正文" }
        var query = parameters
        var fields = form
        if (endpoint.authentication != BiliAuthentication.OPTIONAL) {
            val session = cookies.get(Url(base.trimEnd('/') + endpoint.path))
            if (session.none { (val name, val value) -> name == "SESSDATA" && value.isNotBlank() }) {
                throw BiliApiException(BiliErrorKind.AUTHENTICATION)
            }
            if (endpoint.authentication == BiliAuthentication.CSRF) {
                val csrf =
                    session.firstOrNull { (val name, val value) -> name == "bili_jct" && value.isNotBlank() }?.value
                        ?: throw BiliApiException(BiliErrorKind.AUTHENTICATION)
                if (endpoint.bodyFormat == BiliBodyFormat.JSON) query = query + ("csrf" to csrf)
                else fields = fields + ("csrf" to csrf)
            }
        }
        if (endpoint.device) auth.ensureDevice()
        if (endpoint.signed) query = signer.sign(query)
        val data = http.json(
            base, endpoint.path, query,
            form = fields.takeIf { endpoint.method == BiliMethod.POST && endpoint.bodyFormat == BiliBodyFormat.FORM },
            body = if (endpoint.method == BiliMethod.POST && endpoint.bodyFormat == BiliBodyFormat.JSON) body
                ?: emptyMap<String, String>() else null,
            responseField = endpoint.responseField, allowCodes = endpoint.allowCodes, checkCode = endpoint.checkCode
        )
        return try {
            endpoint.decode(data)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: BiliApiException) {
            throw ex
        } catch (_: Exception) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
    }

    suspend fun read(
        path: String, parameters: Map<String, String> = emptyMap(),
        signed: Boolean = false, authenticated: Boolean = false,
        service: BiliService = BiliService.API, responseField: String? = "data", device: Boolean = false
    ): JsonNode = execute(
        BiliEndpoint(
            path, service, signed = signed,
            authentication = if (authenticated) BiliAuthentication.SESSION else BiliAuthentication.OPTIONAL,
            responseField = responseField, device = device, decode = { it }), parameters
    )

    suspend fun write(
        path: String, parameters: Map<String, String> = emptyMap(), service: BiliService = BiliService.API,
        device: Boolean = false
    ): JsonNode = execute(
        BiliEndpoint(path, service, BiliMethod.POST, BiliAuthentication.CSRF, device = device, decode = { it }),
        form = parameters
    )

    suspend fun writeJson(path: String, body: Any): JsonNode = execute(
        BiliEndpoint(
            path, method = BiliMethod.POST, authentication = BiliAuthentication.CSRF,
            bodyFormat = BiliBodyFormat.JSON, decode = { it }), body = body
    )
}

/**
 * 仅省略未指定的参数,保留空字符串和零值的接口语义
 */
internal fun parameters(vararg values: Pair<String, Any?>): Map<String, String> =
    values.mapNotNull { [key, value] -> value?.let { key to it.toString() } }.toMap()
