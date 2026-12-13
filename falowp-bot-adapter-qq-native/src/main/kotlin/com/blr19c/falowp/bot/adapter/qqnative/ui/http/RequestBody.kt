package com.blr19c.falowp.bot.adapter.qqnative.ui.http

import com.blr19c.falowp.bot.system.json.Json
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.utils.io.*
import tools.jackson.databind.JsonNode

/**
 * 限制请求体大小后再解析JSON
 */
internal suspend fun ApplicationCall.jsonBody(limit: Int): JsonNode {
    require(request.contentType().match(ContentType.Application.Json))
    val channel = receiveChannel()
    val bytes = ByteArray(limit + 1)
    var size = 0
    while (size <= limit) {
        val count = channel.readAvailable(bytes, size, bytes.size - size)
        if (count < 0) break
        size += count
    }
    require(size in 1..limit)
    return try {
        Json.readJsonNode(bytes.copyOf(size))
    } catch (ex: Exception) {
        throw IllegalArgumentException("无效的JSON", ex)
    }
}

/**
 * 读取必填字符串并限制长度
 */
internal fun JsonNode.text(name: String, limit: Int = 128): String {
    val field = path(name)
    require(field.isString)
    return field.asString().trim().also { require(it.isNotEmpty() && it.length <= limit) }
}
