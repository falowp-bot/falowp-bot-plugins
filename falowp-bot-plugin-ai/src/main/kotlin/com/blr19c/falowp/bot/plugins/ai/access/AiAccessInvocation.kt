package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.system.api.BotMessageContext
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.capability.core.CapabilityInfo
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 用户调用固定使用真实消息目标,服务调用可在配置范围内选择目标
 */
internal fun AiAccessCaller.invocation(arguments: JsonNode): CapabilityContext {
    require(arguments.isObject && arguments.has("input")) { "缺少input" }
    val context = context
    if (type == CapabilityIdentity.Type.USER) {
        if (arguments.has("target") || arguments.has("message")) throw SecurityException("用户调用不能切换身份或消息目标")
        return context
    }
    val target = if (arguments.has("target")) {
        requireNotNull(AiAccessClients.target(arguments.path("target"))) { "调用目标不能为空" }
    } else context.target
    if (target != null && allowedTargets?.contains(target) == false) throw SecurityException("目标不在允许调用的范围内")
    val message = arguments.path("message").takeUnless { it.isMissingNode }?.let { value ->
        require(
            value.isObject && value.propertyNames().all { it in setOf("userId", "sourceType", "nickname", "text") }) {
            "消息上下文格式不正确"
        }
        require(value.path("userId").isString && value.path("userId").asString().isNotBlank()) { "消息用户不能为空" }
        require(listOf("nickname", "text").all { !value.has(it) || value.path(it).isString }) { "消息内容必须是字符串" }
        val sourceType = SourceTypeEnum.valueOf(value.path("sourceType").asString(""))
        require(sourceType in setOf(SourceTypeEnum.GROUP, SourceTypeEnum.PRIVATE)) { "只支持群聊和私聊上下文" }
        BotMessageContext(
            value.path("userId").asString(), sourceType,
            value.path("nickname").asString(""), value.path("text").asString("")
        )
    }
    return context.copy(target = target, message = message)
}

/**
 * 服务可指定目标和业务消息上下文,用户工具仅接收能力参数
 */
internal fun AiAccessCaller.schema(info: CapabilityInfo): Map<String, Any> {
    if (type == CapabilityIdentity.Type.USER) return AiCapabilities.schema(info)
    return mapOf(
        "type" to "object",
        "properties" to mapOf(
            "input" to info.inputSchema,
            "target" to Json.readJsonNode("""{"type":"object","properties":{"adapterId":{"type":"string","minLength":1},"botId":{"type":"string","minLength":1},"sourceId":{"type":"string","minLength":1}},"required":["adapterId","botId","sourceId"],"additionalProperties":false}"""),
            "message" to Json.readJsonNode("""{"type":"object","description":"服务自主调用消息插件的业务上下文,执行身份和权限仍属于服务","properties":{"userId":{"type":"string","minLength":1},"sourceType":{"enum":["GROUP","PRIVATE"]},"nickname":{"type":"string"},"text":{"type":"string"}},"required":["userId","sourceType"],"additionalProperties":false}""")
        ),
        "required" to listOf("input"),
        "additionalProperties" to false
    )
}
