package com.blr19c.falowp.bot.plugins.bili.api.client

import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 读取接口必须返回的字符串或数字标识
 */
internal fun JsonNode.requiredText(key: String): String {
    val value = path(key)
    if (!value.isString && !value.isIntegralNumber) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    return value.asString().takeIf { it.isNotBlank() } ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
}

/**
 * 校验B站数字标识
 */
internal fun requireId(id: String) {
    require(id.matches(Regex("[1-9][0-9]{0,19}"))) { "B站标识必须为正整数" }
}

/**
 * 转换响应模型,解析异常统一为接口错误
 */
internal inline fun <reified T : Any> decodeResponse(data: JsonNode): T {
    return try {
        Json.readObj<T>(data)
    } catch (_: Exception) {
        throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    }
}

/**
 * 读取必需的整数,不把缺失字段当成零
 */
internal fun JsonNode.requiredInt(key: String): Int {
    val value = path(key)
    if (!value.isIntegralNumber || !value.canConvertToInt()) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    return value.asInt()
}
