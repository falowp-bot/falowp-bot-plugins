package com.blr19c.falowp.bot.plugins.bili.api.client

import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.net.URI

/**
 * 内置服务地址,可通过客户端配置替换为代理或本地验证服务
 */
enum class BiliService { API, LIVE, PASSPORT, WEB, SUGGEST, DYNAMIC, MEMBER }

/**
 * Web接口使用的请求方法
 */
enum class BiliMethod { GET, POST }

/**
 * POST正文编码
 */
enum class BiliBodyFormat { FORM, JSON, MULTIPART }

/**
 * 登录要求,CSRF同时校验登录并自动附加CSRF参数
 */
enum class BiliAuthentication { OPTIONAL, SESSION, CSRF }

/**
 * 可扩展接口定义,decode接收已通过业务状态检查的响应数据
 * responseField为null时保留完整响应,否则提取指定顶层字段
 *
 * @param device 是否需要设备标识
 * @param allowCodes 除0以外允许交给调用方处理的业务状态码
 * @param checkCode 是否校验标准业务状态码,无状态码的接口可关闭校验
 * @param baseUrl 仅用于内置服务以外的HTTPS接口,Cookie仍按域名隔离
 */
class BiliEndpoint<T>(
    val path: String,
    val service: BiliService = BiliService.API,
    val method: BiliMethod = BiliMethod.GET,
    val authentication: BiliAuthentication = BiliAuthentication.OPTIONAL,
    val signed: Boolean = false,
    val bodyFormat: BiliBodyFormat = BiliBodyFormat.FORM,
    val responseField: String? = "data",
    val baseUrl: String? = null,
    val device: Boolean = false,
    val allowCodes: Set<Int> = emptySet(),
    val checkCode: Boolean = true,
    decode: (JsonNode) -> T
) {
    private val decoder = decode

    internal fun decode(data: JsonNode): T = decoder(data)

    init {
        require(path.startsWith('/') && !path.startsWith("//") && '?' !in path && '#' !in path) {
            "接口路径必须为绝对路径,查询参数单独传入"
        }
        require(authentication != BiliAuthentication.CSRF || method == BiliMethod.POST) {
            "CSRF接口必须使用POST"
        }
        baseUrl?.let {
            val uri = URI(it)
            require(
                uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
                        uri.rawQuery == null && uri.rawFragment == null && uri.path.orEmpty() in setOf("", "/")
            )
        }
    }
}

/**
 * 使用system的Jackson配置解析具体类型,支持List和嵌套泛型
 */
@Suppress("SameParameterValue")
inline fun <reified T : Any> biliJsonEndpoint(
    path: String,
    service: BiliService = BiliService.API,
    method: BiliMethod = BiliMethod.GET,
    authentication: BiliAuthentication = BiliAuthentication.OPTIONAL,
    signed: Boolean = false,
    bodyFormat: BiliBodyFormat = BiliBodyFormat.FORM,
    responseField: String? = "data",
    baseUrl: String? = null,
    device: Boolean = false,
    allowCodes: Set<Int> = emptySet(),
    checkCode: Boolean = true
): BiliEndpoint<T> = BiliEndpoint(
    path, service, method, authentication, signed, bodyFormat, responseField, baseUrl, device, allowCodes, checkCode
) {
    Json.readObj<T>(it)
}

/**
 * 外部业务接口只依赖此入口,无需继承客户端或接触内部HTTP实现
 */
interface BiliApiTransport {
    /**
     * parameters用于URL查询,form用于普通表单或分段表单POST,body仅用于JSON POST
     * POST不会自动重试,协程取消直接向上传播
     */
    suspend fun <T> execute(
        endpoint: BiliEndpoint<T>, parameters: Map<String, String> = emptyMap(),
        form: Map<String, String> = emptyMap(), body: Any? = null
    ): T
}
