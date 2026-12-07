package com.blr19c.falowp.bot.plugins.ai.capability

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.capability.CapabilityContext
import com.blr19c.falowp.bot.system.capability.CapabilityInfo
import com.blr19c.falowp.bot.system.capability.CapabilityManagement
import com.blr19c.falowp.bot.system.capability.CapabilityOptions
import com.blr19c.falowp.bot.system.json.Json
import java.security.MessageDigest
import tools.jackson.databind.JsonNode

/**
 * AI和外部工具共用的能力入口
 */
internal object AiCapabilities {
    fun context(botApi: BotApi): CapabilityContext {
        val message = botApi.receiveMessage
        val allowed = AiConfig.node("capabilities")
        require(allowed.isMissingNode || allowed.isNull || allowed.isArray) { "能力白名单必须是数组" }
        require(!allowed.isArray || allowed.all { it.isString && it.asString().isNotBlank() }) { "能力ID不能为空" }
        return CapabilityContext(
            callerId = "ai:chat:${identity(botApi)}",
            auth = message.sender.auth,
            capabilities = if (allowed.isArray) allowed.iterator().asSequence().map { it.asString() }.toSet() else null,
            botApi = botApi
        )
    }

    /**
     * 使用完整来源计算会话标识,昵称变化不影响历史
     */
    fun identity(botApi: BotApi): String {
        (val sender, val source, val self, val adapter) = botApi.receiveMessage
        return digest(
            Json.toJsonString(
                listOf(
                    adapter.id, self.id, source.type.name,
                    source.id, sender.id
                )
            )
        )
    }

    fun toolName(id: String): String = "falowp_${digest(id).take(48)}"

    fun schema(info: CapabilityInfo): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf("input" to info.inputSchema),
        "required" to listOf("input"),
        "additionalProperties" to false
    )

    fun tools(context: CapabilityContext): List<CapabilityInfo> = CapabilityManagement.infos(context)

    suspend fun invoke(info: CapabilityInfo, context: CapabilityContext, arguments: JsonNode): JsonNode {
        require(arguments.isObject && arguments.has("input") && arguments.propertyNames().all { it == "input" }) {
            "工具参数必须是仅包含input的对象"
        }
        return CapabilityManagement.invoke(info.id, context, arguments.path("input"), CapabilityOptions())
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
