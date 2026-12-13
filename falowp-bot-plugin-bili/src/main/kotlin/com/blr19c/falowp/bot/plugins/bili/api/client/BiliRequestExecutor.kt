package com.blr19c.falowp.bot.plugins.bili.api.client

import com.blr19c.falowp.bot.plugins.bili.api.auth.AuthApi
import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliCookies
import com.blr19c.falowp.bot.plugins.bili.api.auth.WbiSigner
import io.ktor.client.request.forms.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.security.MessageDigest
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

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
            BiliService.MEMBER -> http.config.memberBase
            BiliService.WEB -> http.config.webBase
        }
        require(endpoint.method == BiliMethod.POST || form.isEmpty() && body == null) { "GET不能带正文" }
        require(body == null || endpoint.bodyFormat == BiliBodyFormat.JSON ||
                endpoint.bodyFormat == BiliBodyFormat.MULTIPART && body is BiliFilePart) { "正文与接口编码不匹配" }
        require(endpoint.bodyFormat != BiliBodyFormat.JSON || form.isEmpty()) { "JSON接口不能带表单正文" }
        var query = parameters
        var fields = form
        var payload = body
        if (endpoint.device) auth.ensureDevice()
        var cookieHeader: String? = null
        if (endpoint.authentication != BiliAuthentication.OPTIONAL) {
            val session = cookies.get(Url(base.trimEnd('/') + endpoint.path))
            if (session.cookieValue("SESSDATA") == null) {
                throw BiliApiException(BiliErrorKind.AUTHENTICATION)
            }
            //签名、限流和发送期间可能刷新登录状态,CSRF和Cookie必须来自同一次读取
            cookieHeader = session.joinToString("; ", transform = ::renderCookieHeader)
            if (currentCoroutineContext()[MemberAccount] != null) session.accountId()
            if (endpoint.authentication == BiliAuthentication.CSRF) {
                val csrf = session.cookieValue("bili_jct")
                    ?: throw BiliApiException(BiliErrorKind.AUTHENTICATION)
                if (endpoint.bodyFormat == BiliBodyFormat.JSON ||
                    endpoint.bodyFormat == BiliBodyFormat.MULTIPART && endpoint.service == BiliService.MEMBER
                ) {
                    query = query + ("csrf" to csrf)
                    //创作中心同时校验查询参数和投稿正文中的CSRF
                    if (endpoint.service == BiliService.MEMBER && body is Map<*, *>) {
                        payload = body + ("csrf" to csrf)
                    }
                }
                if (endpoint.bodyFormat != BiliBodyFormat.JSON) {
                    fields = fields + ("csrf" to csrf)
                    if (endpoint.service == BiliService.LIVE || endpoint.service == BiliService.DYNAMIC) {
                        fields = fields + ("csrf_token" to csrf)
                    }
                    if (endpoint.signed) query = query + ("csrf" to csrf)
                }
            }
        }
        if (endpoint.signed) query = signer.sign(query)
        if (endpoint.method == BiliMethod.POST) {
            when (endpoint.bodyFormat) {
                BiliBodyFormat.FORM -> Unit
                BiliBodyFormat.JSON -> payload = payload ?: emptyMap<String, String>()
                BiliBodyFormat.MULTIPART -> payload = MultiPartFormDataContent(formData {
                    fields.forEach { [key, value] -> append(key, value) }
                    if (body is BiliFilePart) append(body.field, body.bytes, Headers.build {
                        append(HttpHeaders.ContentType, body.contentType)
                        append(HttpHeaders.ContentDisposition, "filename=\"${body.name}\"")
                    })
                })
            }
        }
        val data = http.json(
            base, endpoint.path, query,
            form = fields.takeIf { endpoint.method == BiliMethod.POST && endpoint.bodyFormat == BiliBodyFormat.FORM },
            body = payload, cookieHeader = cookieHeader,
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

    suspend fun memberId(): String = cookies.get(Url(http.config.memberBase + "/")).accountId()

    suspend fun <T> asMember(id: String, block: suspend () -> T): T {
        val expected = currentCoroutineContext()[MemberAccount]
        check(expected == null || expected.id == id) { "投稿账号不一致" }
        return withContext(MemberAccount(id)) { block() }
    }

    private fun List<Cookie>.cookieValue(key: String): String? =
        firstOrNull { (val name, val value) -> name == key && value.isNotBlank() }?.value

    private suspend fun List<Cookie>.accountId(): String {
        val token = cookieValue("SESSDATA")
            ?: throw BiliApiException(BiliErrorKind.AUTHENTICATION)
        val id = cookieValue("DedeUserID")
            ?: MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).toHexString()
        val expected = currentCoroutineContext()[MemberAccount]
        if (expected != null && id != expected.id) throw BiliApiException(BiliErrorKind.AUTHENTICATION)
        return id
    }

    private class MemberAccount(val id: String) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<MemberAccount>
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

    suspend fun writeJson(
        path: String, body: Any, service: BiliService = BiliService.API, parameters: Map<String, String> = emptyMap()
    ): JsonNode = execute(
        BiliEndpoint(
            path, service, BiliMethod.POST, BiliAuthentication.CSRF,
            bodyFormat = BiliBodyFormat.JSON, decode = { it }), parameters, body = body
    )
}

/**
 * 仅省略未指定的参数,保留空字符串和零值的接口语义
 */
internal fun parameters(vararg values: Pair<String, Any?>): Map<String, String> =
    values.mapNotNull { [key, value] -> value?.let { key to it.toString() } }.toMap()

/**
 * 分段表单中的单个文件,文件名由内置接口指定
 */
internal class BiliFilePart(val field: String, val name: String, val contentType: String, val bytes: ByteArray)
