package com.blr19c.falowp.bot.plugins.ai.chat

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.io.readBoundedText
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import tools.jackson.databind.JsonNode

/**
 * OpenAI兼容模型请求与响应校验
 */
internal object AiChatModel {
    suspend fun complete(client: HttpClient, messages: List<JsonNode>, tools: List<Any>): JsonNode {
        val apiKey = AiConfig.property("apiKey").trim()
        val model = AiConfig.property("model").trim()
        require(apiKey.isNotEmpty() && model.isNotEmpty()) { "请配置AI的apiKey和model" }
        val body = mutableMapOf("model" to model, "messages" to messages, "stream" to false)
        AiConfig.property("temperature") { "" }.toDoubleOrNull()?.let { body["temperature"] = it }
        if (tools.isNotEmpty()) body["tools"] = tools
        val requestBody = Json.toJsonString(body)
        require(requestBody.length <= 32 * 1024 * 1024) { "AI上下文过长,请缩小任务范围" }
        val response = client.post(endpoint(AiConfig.property("baseUrl") { "https://api.openai.com" })) {
            timeout {
                val timeoutMillis = AiConfig.property("timeoutMillis") { "120000" }.toLong()
                requestTimeoutMillis = timeoutMillis
                socketTimeoutMillis = timeoutMillis
            }
            bearerAuth(apiKey)
            contentType(ContentType.Application.Json)
            setBody(requestBody)
        }
        check(response.status.isSuccess()) { "模型服务返回HTTP ${response.status.value}" }
        val result = Json.readJsonNode(response.bodyAsChannel().readBoundedText(4194304))
        val choice = result.path("choices").path(0)
        check(choice.path("finish_reason").asString() != "length") { "模型输出超过长度限制" }
        val message = choice.path("message")
        check(message.isObject && message.path("role").asString() == "assistant") { "模型服务没有返回有效消息" }
        return message
    }

    internal fun endpoint(baseUrl: String): String {
        val url = baseUrl.trim().trimEnd('/')
        require(Url(url).protocol.name in setOf("http", "https")) { "AI地址必须使用HTTP或HTTPS" }
        return when {
            url.endsWith("/chat/completions") -> url
            url.endsWith("/v1") -> "$url/chat/completions"
            else -> "$url/v1/chat/completions"
        }
    }
}
