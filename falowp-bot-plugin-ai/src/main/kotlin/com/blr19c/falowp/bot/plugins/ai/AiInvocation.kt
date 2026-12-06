package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.api.BotMessageContext
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.CapabilityContext
import com.blr19c.falowp.bot.system.capability.CapabilityInfo
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 外部管理员可以为每次调用选择目标和代执行用户,不改变客户端配置
 */
internal fun AiAccessCaller.invocation(arguments: JsonNode): CapabilityContext {
    require(arguments.isObject && arguments.has("input")) { "缺少input" }
    if (!arguments.has("target") && !arguments.has("message")) return context
    if (!fullAccess) throw SecurityException("只有完全访问的管理员可以指定调用上下文")
    val target = if (arguments.has("target")) {
        val value = arguments.path("target")
        require(value.isObject && value.propertyNames().all { it in setOf("adapterId", "botId", "sourceId") }) { "目标格式不正确" }
        require(listOf("adapterId", "botId", "sourceId").all { value.path(it).isString && value.path(it).asString().isNotBlank() }) { "目标配置不完整" }
        BotTarget(value.path("adapterId").asString(), value.path("botId").asString(), value.path("sourceId").asString())
    } else context.target
    val message = if (arguments.has("message")) {
        val value = arguments.path("message")
        require(value.isObject && value.propertyNames().all { it in setOf("userId", "sourceType", "nickname", "text") }) { "消息上下文格式不正确" }
        require(value.path("userId").isString && value.path("sourceType").isString) { "缺少用户或会话类型" }
        require(listOf("nickname", "text").all { !value.has(it) || value.path(it).isString }) { "昵称和正文必须是字符串" }
        BotMessageContext(
            value.path("userId").asString(), SourceTypeEnum.valueOf(value.path("sourceType").asString()),
            value.path("nickname").asString(""), value.path("text").asString("")
        )
    } else null
    return context.copy(target = target, message = message)
}

/**
 * 内置聊天使用原有工具参数,外部完全访问的管理员另行获得目标和用户参数
 */
internal fun AiAccessCaller.schema(info: CapabilityInfo): Map<String, Any> {
    if (!fullAccess) return AiCapabilities.schema(info)
    return mapOf(
        "type" to "object",
        "properties" to mapOf(
            "input" to info.inputSchema,
            "target" to Json.readJsonNode("""{"type":"object","properties":{"adapterId":{"type":"string","minLength":1},"botId":{"type":"string","minLength":1},"sourceId":{"type":"string","minLength":1}},"required":["adapterId","botId","sourceId"],"additionalProperties":false}"""),
            "message" to Json.readJsonNode("""{"type":"object","description":"管理员代指定用户执行命令,权限仍来自客户端配置","properties":{"userId":{"type":"string","minLength":1},"sourceType":{"enum":["GROUP","PRIVATE"]},"nickname":{"type":"string"},"text":{"type":"string"}},"required":["userId","sourceType"],"additionalProperties":false}""")
        ),
        "required" to listOf("input"),
        "additionalProperties" to false
    )
}
