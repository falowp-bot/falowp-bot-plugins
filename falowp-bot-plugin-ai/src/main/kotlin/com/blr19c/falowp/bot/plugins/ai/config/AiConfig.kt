package com.blr19c.falowp.bot.plugins.ai.config

import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.configProperty
import tools.jackson.databind.JsonNode

/**
 * AI配置入口,配置路径不随内部包结构变化
 */
internal object AiConfig {
    private const val PREFIX = "bot.plugin.ai."

    fun node(key: String): JsonNode = config(if (key.isEmpty()) PREFIX.dropLast(1) else PREFIX + key).toJsonNode()
    fun access(): JsonNode = node("access")
    fun property(key: String): String = configProperty(PREFIX + key)
    fun property(key: String, defaultValue: (String) -> String): String = configProperty(PREFIX + key, defaultValue)

    fun mode(value: JsonNode = node("messageMode")): String = value.asString("mention").also {
        require(it in setOf("all", "mention", "mention_followup")) {
            "AI消息模式必须是all、mention或mention_followup"
        }
    }

    fun maxInvocations(): Int = integer("access.maxInvocations", 256, 4096).toInt()

    fun invocationSeconds(): Long = integer("access.invocationSeconds", 600, 3600)

    fun followUpSeconds(): Long = integer("followUpSeconds", 120, 3600)
    fun resourceMaxBytes(): Long = integer("resources.maxBytes", 5 * 1024 * 1024, 100 * 1024 * 1024)
    fun resourceCacheMillis(): Long = integer("resources.cacheSeconds", 7200, 604800) * 1000

    private fun integer(key: String, default: Long, max: Long): Long {
        val value = node(key)
        if (value.isMissingNode || value.isNull) return default
        require(value.isIntegralNumber && value.canConvertToLong()) { "AI配置必须是整数:$key" }
        return value.asLong().also { require(it in 1..max) { "AI配置超出范围:$key" } }
    }
}
