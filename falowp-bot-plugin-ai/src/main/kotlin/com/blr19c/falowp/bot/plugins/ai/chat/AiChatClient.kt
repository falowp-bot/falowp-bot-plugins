package com.blr19c.falowp.bot.plugins.ai.chat

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.io.readBoundedText
import com.blr19c.falowp.bot.plugins.ai.resource.AiResourceMessage
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.web.webclient
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import tools.jackson.databind.JsonNode

/**
 * OpenAI兼容接口的聊天和工具调用
 */
internal object AiChatClient {
    suspend fun run(botApi: BotApi, session: AiChatSession, resources: AiResourceMessage): String {
        val timeout = AiConfig.property("timeoutMillis") { "120000" }.toLong()
        require(timeout in 1000..600000) { "AI调用超时必须在1000到600000毫秒之间" }
        return withTimeout(timeout.milliseconds) {
            val context = AiCapabilities.context(botApi)
            val infos = AiCapabilities.tools(context).associateBy { AiCapabilities.toolName(it.id) }
            val tools = infos.map { [name, info] ->
                mapOf(
                    "type" to "function", "function" to mapOf(
                        "name" to name,
                        "description" to "${info.name}: ${info.desc}; 能力ID:${info.id}; 只读:${info.readOnly}",
                        "parameters" to AiCapabilities.schema(info)
                    )
                )
            }
            val messages = session.messages(botApi).toMutableList()
            val content = AiResourceInput.content(resources)
            messages.add(Json.readJsonNode(Json.toJsonString(mapOf("role" to "user", "content" to content))))
            val iterations = AiConfig.property("maxIterations") { "10" }.toInt()
            require(iterations in 1..50) { "AI最大执行轮数必须在1到50之间" }
            webclient().config { followRedirects = false }.use { client ->
                repeat(iterations) {
                    val assistant = complete(client, messages, tools)
                    val calls = assistant.path("tool_calls")
                    if (!calls.isArray || calls.isEmpty) {
                        val answer = assistant.path("content").takeIf { it.isString }?.asString()
                            ?: assistant.path("refusal").takeIf { it.isString }?.asString()
                        check(!answer.isNullOrBlank()) { "模型没有返回有效回复" }
                        return@withTimeout answer.trim()
                    }
                    require(calls.size() <= 32) { "单轮工具调用过多" }
                    val ids = calls.iterator().asSequence().map { it.path("id").asString() }.toList()
                    require(ids.all { it.isNotBlank() } && ids.distinct().size == ids.size) { "工具调用ID重复或为空" }
                    require(calls.all { it.path("type").asString() == "function" }) { "不支持的工具调用类型" }
                    messages.add(assistant)
                    for (call in calls) {
                        val callId = call.path("id").asString()
                        require(callId.isNotBlank()) { "模型未返回工具调用ID" }
                        val result = try {
                            val info = infos[call.path("function").path("name").asString()]
                                ?: throw IllegalArgumentException("工具不存在或没有调用权限")
                            val args = Json.readJsonNode(call.path("function").path("arguments").asString())
                            Json.toJsonString(AiCapabilities.invoke(info, AiCapabilities.context(botApi), args))
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Json.toJsonString(mapOf("error" to (ex.message ?: "工具执行失败")))
                        }
                        messages.add(
                            Json.readJsonNode(
                                Json.toJsonString(
                                    mapOf(
                                        "role" to "tool",
                                        "tool_call_id" to callId,
                                        "content" to if (result.length <= 64000) result else result.take(64000) + "\n[结果过长,已截断]"
                                    )
                                )
                            )
                        )
                    }
                }
                throw IllegalStateException("AI已达到最大执行轮数,请缩小任务范围")
            }
        }
    }

    private suspend fun complete(client: HttpClient, messages: List<JsonNode>, tools: List<Any>): JsonNode {
        val apiKey = AiConfig.property("apiKey").trim()
        val model = AiConfig.property("model").trim()
        require(apiKey.isNotEmpty() && model.isNotEmpty()) { "请配置AI的apiKey和model" }
        val body = mutableMapOf("model" to model, "messages" to messages, "stream" to false)
        AiConfig.property("temperature") { "" }.toDoubleOrNull()?.let { body["temperature"] = it }
        if (tools.isNotEmpty()) body["tools"] = tools
        val requestBody = Json.toJsonString(body)
        require(requestBody.length <= 32 * 1024 * 1024) { "AI上下文过长,请缩小任务范围" }
        val response = client.post(endpoint(AiConfig.property("baseUrl") { "https://api.openai.com" })) {
            timeout { requestTimeoutMillis = AiConfig.property("timeoutMillis") { "120000" }.toLong() }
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
