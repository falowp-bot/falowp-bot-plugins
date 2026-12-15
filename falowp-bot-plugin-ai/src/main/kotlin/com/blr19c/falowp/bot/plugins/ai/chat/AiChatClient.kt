package com.blr19c.falowp.bot.plugins.ai.chat

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.resource.AiResourceMessage
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.web.webclient
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import tools.jackson.databind.JsonNode

/**
 * 本轮聊天与工具调用流程,模型传输和工具执行分别处理
 */
internal object AiChatClient {
    suspend fun run(botApi: BotApi, history: List<JsonNode>, resources: AiResourceMessage): AiChatResult {
        val timeout = AiConfig.property("timeoutMillis") { "120000" }.toLong()
        require(timeout in 1000..600000) { "AI调用超时必须在1000到600000毫秒之间" }
        return withTimeout(timeout.milliseconds) {
            val tools = AiChatTools(botApi)
            val messages = history.toMutableList()
            val content = AiResourceInput.content(resources)
            messages.add(Json.readJsonNode(Json.toJsonString(mapOf("role" to "user", "content" to content))))
            val iterations = AiConfig.property("maxIterations") { "10" }.toInt()
            require(iterations in 1..50) { "AI最大执行轮数必须在1到50之间" }
            webclient().config { followRedirects = false }.use { client ->
                repeat(iterations) {
                    val assistant = AiChatModel.complete(client, messages, tools.definitions)
                    val calls = assistant.path("tool_calls")
                    if (!calls.isArray || calls.isEmpty) {
                        val answer = assistant.path("content").takeIf { it.isString }?.asString()
                            ?: assistant.path("refusal").takeIf { it.isString }?.asString()
                        check(!answer.isNullOrBlank()) { "模型没有返回有效回复" }
                        return@withTimeout AiChatResult.Answer(answer.trim())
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
                            val info = tools.info(call)
                            val output = tools.invoke(info, call)
                            if (info.messagePluginId != null) {
                                return@withTimeout AiChatResult.Handoff(info.name)
                            }
                            if (info.id == "system.bot.sendReply") return@withTimeout AiChatResult.Replied
                            Json.toJsonString(output)
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            Json.toJsonString(CapabilityFailure.from(ex))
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

}
