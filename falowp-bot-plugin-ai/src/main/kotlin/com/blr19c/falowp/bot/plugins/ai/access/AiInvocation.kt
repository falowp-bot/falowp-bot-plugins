package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.system.api.BotMessageContext
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.CapabilityContext
import com.blr19c.falowp.bot.system.capability.CapabilityInfo
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 外部调用按授权范围选择目标,完整管理员可以指定代执行用户
 */
internal fun AiAccessCaller.invocation(arguments: JsonNode): CapabilityContext {
    require(arguments.isObject && arguments.has("input")) { "缺少input" }
    if (!arguments.has("target") && !arguments.has("message")) return context
    val target = if (arguments.has("target")) {
        requireNotNull(AiAccessClients.target(arguments.path("target"))) { "调用目标不能为空" }
    } else context.target
    if (!fullAccess && arguments.has("target") && target !in allowedTargets) throw SecurityException("目标不在允许调用的范围内")
    if (!fullAccess && arguments.has("message")) throw SecurityException("只有完全访问的管理员可以代用户调用")
    val message = if (arguments.has("message")) {
        val value = arguments.path("message")
        require(
            value.isObject && value.propertyNames()
                .all { it in setOf("userId", "sourceType", "nickname", "text") }) { "消息上下文格式不正确" }
        require(value.path("userId").isString && value.path("sourceType").isString) { "缺少用户或会话类型" }
        require(
            listOf(
                "nickname",
                "text"
            ).all { !value.has(it) || value.path(it).isString }) { "昵称和正文必须是字符串" }
        BotMessageContext(
            value.path("userId").asString(), SourceTypeEnum.valueOf(value.path("sourceType").asString()),
            value.path("nickname").asString(""), value.path("text").asString("")
        )
    } else null
    return context.copy(target = target, message = message)
}

/**
 * 内置聊天使用原有工具参数,外部客户端按权限获得目标和用户参数
 */
internal fun AiAccessCaller.schema(info: CapabilityInfo): Map<String, Any> {
    if (!fullAccess && allowedTargets.isEmpty()) return AiCapabilities.schema(info)
    return mapOf(
        "type" to "object",
        "properties" to mapOf(
            "input" to info.inputSchema,
            "target" to Json.readJsonNode("""{"type":"object","properties":{"adapterId":{"type":"string","minLength":1},"botId":{"type":"string","minLength":1},"sourceId":{"type":"string","minLength":1}},"required":["adapterId","botId","sourceId"],"additionalProperties":false}"""),
            "message" to Json.readJsonNode("""{"type":"object","description":"管理员代指定用户执行命令,权限仍来自客户端配置","properties":{"userId":{"type":"string","minLength":1},"sourceType":{"enum":["GROUP","PRIVATE"]},"nickname":{"type":"string"},"text":{"type":"string"}},"required":["userId","sourceType"],"additionalProperties":false}""")
        ).filterKeys { fullAccess || it != "message" },
        "required" to listOf("input"),
        "additionalProperties" to false
    )
}
