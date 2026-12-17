package com.blr19c.falowp.bot.plugins.ai.chat

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.system.TextTemplates
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.capability.core.CapabilityInfo
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 本轮模型工具目录和执行,消息插件成功执行后接管回复
 */
internal class AiChatTools(private val botApi: BotApi) {
    private val messages = TextTemplates("bot.plugin.ai.messages")
    private val infos = AiCapabilities.tools(AiCapabilities.context(botApi))
        .associateBy { AiCapabilities.toolName(it.id) }

    val definitions: List<Any> = infos.map { [name, info] ->
        mapOf(
            "type" to "function", "function" to mapOf(
                "name" to name,
                "description" to "${info.name}: ${info.desc}; 能力ID:${info.id}; 只读:${info.readOnly}",
                "parameters" to AiCapabilities.schema(info)
            )
        )
    }

    fun info(call: JsonNode): CapabilityInfo = infos[call.path("function").path("name").asString()]
        ?: throw IllegalArgumentException("工具不存在或没有调用权限")

    suspend fun invoke(info: CapabilityInfo, call: JsonNode): JsonNode {
        val arguments = Json.readJsonNode(call.path("function").path("arguments").asString())
        require(arguments.isObject && arguments.has("input") && arguments.propertyNames().all { it == "input" }) {
            "工具参数必须是仅包含input的对象"
        }
        val context = AiCapabilities.context(botApi)
        AiCapabilities.tool(info.id, context)
        if (info.messagePluginId != null) botApi.sendReplyIfNotBlank(messages("handoff", "name" to info.name))
        return AiCapabilities.invoke(info.id, context, arguments.path("input"))
    }
}
