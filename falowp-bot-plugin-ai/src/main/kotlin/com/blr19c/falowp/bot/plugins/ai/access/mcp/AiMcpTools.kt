package com.blr19c.falowp.bot.plugins.ai.access.mcp

import com.blr19c.falowp.bot.plugins.ai.access.AiAccessCaller
import com.blr19c.falowp.bot.plugins.ai.access.schema
import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure
import com.blr19c.falowp.bot.system.capability.core.CapabilityInfo
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * MCP工具描述和结果,使用result对象属性承载系统能力的任意返回类型
 */
internal object AiMcpTools {
    fun definition(info: CapabilityInfo, caller: AiAccessCaller, structured: Boolean): Map<String, Any> {
        val tool = mutableMapOf(
            "name" to AiCapabilities.toolName(info.id), "title" to info.name,
            "description" to "${info.desc}; 能力ID:${info.id}",
            "inputSchema" to caller.schema(info),
            "annotations" to mapOf("readOnlyHint" to info.readOnly)
        )
        if (structured) tool["outputSchema"] = mapOf(
            "type" to "object",
            "properties" to mapOf("result" to info.outputSchema),
            "required" to listOf("result"),
            "additionalProperties" to false
        )
        return tool
    }

    fun success(output: JsonNode, structured: Boolean): Map<String, Any> {
        if (!structured) return content(Json.toJsonString(output), false)
        val value = mapOf("result" to output)
        return content(Json.toJsonString(value), false) + ("structuredContent" to value)
    }

    fun failure(exception: Exception): Map<String, Any> =
        content(Json.toJsonString(CapabilityFailure.from(exception)), true)

    private fun content(text: String, failed: Boolean): Map<String, Any> = mapOf(
        "content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to failed
    )
}
