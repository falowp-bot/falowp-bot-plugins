package com.blr19c.falowp.bot.plugins.ai.capability

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.capability.core.*
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.security.MessageDigest

/**
 * AI和外部工具共用的能力入口
 */
internal object AiCapabilities {
    fun context(botApi: BotApi): CapabilityContext {
        val message = botApi.receiveMessage
        val allowed = AiConfig.node("capabilities")
        require(allowed.isMissingNode || allowed.isNull || allowed.isArray) { "能力白名单必须是数组" }
        require(!allowed.isArray || allowed.all { it.isString && it.asString().isNotBlank() }) { "能力ID不能为空" }
        val target = AdapterApplication.targetOf(message)
        return CapabilityContext(
            callerId = "ai:chat:${identity(botApi)}",
            auth = message.sender.auth,
            capabilities = if (allowed.isArray) allowed.iterator().asSequence().map { it.asString() }.toSet() else null,
            botApi = botApi,
            identity = CapabilityIdentity(message.sender.id, CapabilityIdentity.Type.USER, message.adapter.id),
            allowedTargets = setOf(target)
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

    fun tools(context: CapabilityContext): List<CapabilityInfo> = CapabilityManagement.infos(context).filter { (val messagePluginId, val pluginId) ->
        messagePluginId == null || pluginId?.startsWith("com.blr19c.falowp.bot.plugins.ai.") != true
    }

    /**
     * HTTP直接调用和提交任务同样使用工具范围,避免绕过AI自身消息入口的排除规则
     */
    fun tool(id: String, context: CapabilityContext): CapabilityInfo = tools(context).find { it.id == id }
        ?: throw SecurityException("工具不存在或没有调用权限:$id")

    /**
     * 各接入方式共用工具范围检查,实际授权和执行交给system
     */
    suspend fun invoke(
        id: String,
        context: CapabilityContext,
        input: JsonNode,
        options: CapabilityOptions = CapabilityOptions(),
    ): JsonNode {
        tool(id, context)
        return CapabilityManagement.invoke(id, context, input, options)
    }

    fun submit(
        id: String,
        context: CapabilityContext,
        input: JsonNode,
        options: CapabilityOptions = CapabilityOptions(),
    ): CapabilityExecution {
        tool(id, context)
        return CapabilityManagement.submit(id, context, input, options)
    }

    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
