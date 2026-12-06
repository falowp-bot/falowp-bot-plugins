package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import tools.jackson.core.json.JsonReadFeature
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/**
 * 解析空间 CGI 的 JSON 和回调响应，不执行返回的脚本
 */
internal object NativeQzoneCgiProtocol {
    private val reader = JsonMapper.builder().enable(JsonReadFeature.ALLOW_UNQUOTED_PROPERTY_NAMES)
        .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES).build()

    fun parse(text: String, detail: Boolean = false): JsonNode {
        val source = text.trim().removePrefix("\uFEFF")
        val json = if (source.startsWith("{")) source else {
            val callback = Regex("(?:frameElement\\.callback|[A-Za-z_$][A-Za-z0-9_$]*)\\s*\\(").find(source)
                ?: error("QQ 空间回执格式异常")
            val start = source.indexOf('{', callback.range.last + 1)
            check(start >= 0) { "QQ 空间回执缺少对象" }
            var depth = 0
            var quote: Char? = null
            var escaped = false
            var end = -1
            for (index in start until source.length) {
                val c = source[index]
                if (quote != null) {
                    if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == quote) quote = null
                } else when (c) {
                    '"', '\'' -> quote = c
                    '{' -> depth++
                    '}' -> {
                        depth--; if (depth == 0) {
                            end = index + 1; break
                        }
                    }
                }
            }
            check(end > start && source.substring(end).trimStart().startsWith(")")) { "QQ 空间回执不完整" }
            source.substring(start, end)
        }
        val value = try {
            reader.readTree(json)
        } catch (_: Exception) {
            error("QQ 空间回执不是有效数据")
        }
        check(value.isObject) { "QQ 空间回执不是对象" }
        val codes = listOf("code", "ret", "retcode").mapNotNull { value.get(it) }
        check(
            (codes.isNotEmpty() || (detail && value.path("subcode").asString()
                .toIntOrNull() == 0)) && codes.all { it.asString().toIntOrNull() == 0 }) { "QQ 空间操作未确认成功" }
        value.get("subcode")?.let { check(it.asString().toIntOrNull() == 0) { "QQ 空间操作失败" } }
        return value
    }
}

/**
 * 空间网页接口的固定路由
 */
internal enum class QzoneCgiRoute(val url: String, val write: Boolean = true) {
    PUBLISH("https://user.qzone.qq.com/proxy/domain/taotao.qzone.qq.com/cgi-bin/emotion_cgi_publish_v6"),
    EDIT("https://user.qzone.qq.com/proxy/domain/taotao.qzone.qq.com/cgi-bin/emotion_cgi_update"),
    DELETE("https://user.qzone.qq.com/proxy/domain/taotao.qzone.qq.com/cgi-bin/emotion_cgi_delete_v6"),
    DETAIL("https://user.qzone.qq.com/proxy/domain/taotao.qq.com/cgi-bin/emotion_cgi_msgdetail_v6", false),
    ALBUMS("https://user.qzone.qq.com/proxy/domain/photo.qzone.qq.com/fcgi-bin/fcg_list_album_v3", false),
    PHOTOS("https://h5.qzone.qq.com/proxy/domain/photo.qzone.qq.com/fcgi-bin/cgi_list_photo", false),
    CREATE_ALBUM("https://user.qzone.qq.com/proxy/domain/photo.qzone.qq.com/cgi-bin/cgi_create_album"),
    DELETE_ALBUM("https://user.qzone.qq.com/proxy/domain/photo.qzone.qq.com/cgi-bin/cgi_del_album"),
    DELETE_PHOTO("https://user.qzone.qq.com/proxy/domain/photo.qzone.qq.com/cgi-bin/cgi_del_photo"),
    UPLOAD("https://up.qzone.qq.com/cgi-bin/upload/cgi_upload_image")
}
