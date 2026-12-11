package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import tools.jackson.databind.JsonNode

/**
 * 校验扩展参数中的实际会话，避免参数绕过 system 的目标授权
 */
internal object NativeCapabilityTargets {
    private val privateTargets = setOf(
        "sendPrivateMsg", "forwardFriendSingleMsg", "setInputStatus", "sendLike", "markPrivateMsgAsRead"
    )
    private val readTargets = setOf("markMsgAsRead", "markGroupMsgAsRead", "markPrivateMsgAsRead")

    fun check(context: CapabilityContext, api: QQNativeBotApi, input: JsonNode, id: String) {
        val selected = context.target
        context.checkTarget()
        if (selected == null && context.allowedTargets == null) return

        fun checkSource(id: String) {
            require(id.isNotBlank()) { "能力参数中的会话目标不能为空" }
            require(selected == null || selected.sourceId == id) { "参数中的会话与调用目标不一致" }
            context.checkTarget(id)
        }

        checkReferences(input, ::checkSource)
        val privateTarget = id in privateTargets ||
                id == "sendPoke" && !input.hasNonNull("groupId") ||
                id == "markMsgAsRead" && input.hasNonNull("userId")
        if (privateTarget) {
            checkSource(
                if (input.hasNonNull("userId")) input.path("userId").asString() else api.receiveMessage.sender.id
            )
        }
        if (id in readTargets && input.hasNonNull("messageId")) {
            require(input.hasNonNull("groupId") || input.hasNonNull("userId")) {
                "受限能力调用标记消息已读时必须同时指定群号或 QQ 号"
            }
        }
        if (id == "markAllAsRead") {
            error("限定会话的能力调用不能将所有会话标记已读，请使用单会话已读能力")
        }
        for (chain in input.path("chains")) for (part in chain.path("messages")) {
            if (part.path("type").asString() == "original") {
                checkReferences(part, ::checkSource)
                if (part.hasNonNull("userId")) checkSource(part.path("userId").asString())
                require(part.hasNonNull("groupId") || part.hasNonNull("userId")) {
                    "受限能力调用转发原文时必须指定原文会话"
                }
            }
        }
    }

    /**
     * 分页和资源对象中的群号同样参与校验，卡片 JSON 不作为会话引用解析
     */
    private fun checkReferences(value: JsonNode, checkSource: (String) -> Unit) {
        if (value.isArray) {
            value.forEach { checkReferences(it, checkSource) }
        } else if (value.isObject) {
            if (value.hasNonNull("groupId")) checkSource(value.path("groupId").asString())
            if (value.hasNonNull("target") && value.hasNonNull("group")) checkSource(value.path("target").asString())
            value.properties().filter { it.key !in setOf("chains", "json") }
                .forEach { checkReferences(it.value, checkSource) }
        }
    }
}
