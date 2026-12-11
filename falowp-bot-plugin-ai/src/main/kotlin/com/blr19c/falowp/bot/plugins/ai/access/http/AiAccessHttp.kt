package com.blr19c.falowp.bot.plugins.ai.access.http

import com.blr19c.falowp.bot.plugins.ai.io.readBoundedText
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import tools.jackson.databind.JsonNode

internal suspend fun ApplicationCall.json(value: Any, status: HttpStatusCode = HttpStatusCode.OK) {
    if (!response.isCommitted) respondText(Json.toJsonString(value), ContentType.Application.Json, status)
}

/**
 * 限制接入请求体,包括未声明Content-Length的请求
 */
internal suspend fun ApplicationCall.jsonBody(): JsonNode {
    require(request.contentType().match(ContentType.Application.Json)) { "请求必须使用JSON" }
    val text = receiveChannel().readBoundedText(1048576)
    return try {
        Json.readJsonNode(text)
    } catch (ex: Exception) {
        throw IllegalArgumentException("JSON格式不正确", ex)
    }
}

