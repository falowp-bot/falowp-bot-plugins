package com.blr19c.falowp.bot.adapter.qq.capability

import com.blr19c.falowp.bot.adapter.qq.api.QQBotApi
import com.blr19c.falowp.bot.adapter.qq.expand.event.QQInteractionEvent
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.json.safeString
import tools.jackson.databind.JsonNode

/**
 * 校验扩展参数中的实际会话和回复上下文,避免参数绕过system目标授权
 */
internal object QQCapabilityTargets {
    fun check(context: CapabilityContext, api: QQBotApi, input: JsonNode, id: String) {
        val message = api.receiveMessage
        if (context.identity.type == CapabilityIdentity.Type.USER) {
            require(context.identity.id == message.sender.id) { "消息发送人与调用身份不一致" }
        }
        val sourceId = input.path("sourceId").asString(message.source.id)
        val sourceType = if (id == "qq.sendTyping") SourceTypeEnum.PRIVATE
        else if (input.has("sourceType")) SourceTypeEnum.valueOf(input.path("sourceType").asString())
        else message.source.type
        require(sourceId.isNotBlank()) { "缺少会话目标,请显式指定sourceId" }
        require(sourceType in setOf(SourceTypeEnum.GROUP, SourceTypeEnum.PRIVATE)) { "QQ仅支持单聊和群聊" }
        context.checkTarget(sourceId)
        context.target?.let {
            require(sourceId == it.sourceId && sourceType == message.source.type) { "参数中的会话与调用目标不一致" }
        }
        if (context.auth != ApiAuth.ADMINISTRATOR || context.allowedTargets != null) {
            require(sourceId == message.source.id && sourceType == message.source.type) { "该能力只能操作当前会话" }
        }
        val reply = input.path("reply")
        if (reply.path("type").asString("") in setOf("message", "event")) {
            val expected = if (reply.path("type").asString() == "message") api.replyId(sourceId, sourceType)
            else (message.adapter.data as? JsonNode)?.path("id")?.safeString()
            require(
                sourceId == message.source.id && sourceType == message.source.type &&
                        !expected.isNullOrBlank() && reply.path("id").asString("") == expected
            ) {
                "指定回复ID必须来自当前会话的可信消息或事件"
            }
        }
    }

    /**
     * 交互对象只取可信事件上下文,不接受外部构造的事件身份和ID
     */
    fun interaction(api: QQBotApi): QQInteractionEvent {
        val message = api.receiveMessage
        val event = message.adapter.data as? JsonNode
        require(event?.path("t")?.asString() == "INTERACTION_CREATE") { "当前上下文不是QQ交互事件" }
        val data = event.path("d")
        return QQInteractionEvent(
            message.source, message.sender, data.path("id").safeString(), event.path("id").safeString(),
            data.path("type").asInt(data.path("data").path("type").asInt()), data
        )
    }
}
