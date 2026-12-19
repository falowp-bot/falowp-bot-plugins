package com.blr19c.falowp.bot.adapter.qq.expand

import com.blr19c.falowp.bot.adapter.qq.api.QQBotApi
import com.blr19c.falowp.bot.adapter.qq.capability.QQCapabilityOutputs
import com.blr19c.falowp.bot.adapter.qq.expand.model.QQKeyboard
import com.blr19c.falowp.bot.adapter.qq.expand.model.QQReply
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import io.ktor.http.*
import tools.jackson.databind.JsonNode

/**
 * 发送原生 Markdown；可携带内嵌键盘，不混入文本 content 字段
 * @param content 非空的 Markdown 正文
 * @param sourceId 目标用户或群 OpenID，默认使用当前会话
 * @param sourceType 目标会话类型，仅支持 PRIVATE 和 GROUP
 * @param keyboard 内嵌键盘，null 表示不附带键盘
 * @param reference 是否引用当前消息，缺少引用索引时按普通消息发送
 * @param forceVerifyImageResource 是否校验 Markdown 图片转存结果，默认关闭
 * @param reply 回复模式，默认沿用当前消息或事件
 * @return 平台原始 JSON 响应
 */
@Capability(
    id = "qq.sendMarkdown", name = "发送Markdown",
    desc = "发送原生 Markdown，支持内嵌键盘及图片校验", outputSchema = QQCapabilityOutputs.MESSAGE
)
@CapabilityParam(name = "content", desc = "消息正文，媒体消息可省略，默认为空字符串")
@CapabilityParam(name = "sourceId", desc = "目标用户或群的 OpenID，默认使用当前会话。普通成员只能在当前会话中发送")
@CapabilityParam(name = "sourceType", desc = "默认使用当前会话类型，可选 PRIVATE 或 GROUP")
@CapabilityParam(name = "keyboard", desc = "默认不附带键盘。添加键盘时，请在模板 id 和自定义 content 中任选一项")
@CapabilityParam(name = "reference", desc = "是否引用当前消息，默认 false，缺少引用索引时按普通消息发送")
@CapabilityParam(name = "forceVerifyImageResource", desc = "是否校验 Markdown 图片转存结果，默认 false")
@CapabilityParam(name = "reply", desc = "回复模式默认为 auto，指定的消息或事件 ID 必须来自当前可信上下文")
suspend fun QQBotApi.sendMarkdown(
    content: String,
    sourceId: String = receiveMessage.source.id,
    sourceType: SourceTypeEnum = receiveMessage.source.type,
    keyboard: QQKeyboard? = null,
    reference: Boolean = false,
    forceVerifyImageResource: Boolean = false,
    reply: QQReply = QQReply.Auto,
): JsonNode {
    require(content.isNotBlank()) { "Markdown 内容不能为空" }
    val body = mutableMapOf(
        "msg_type" to 2, "markdown" to mapOf(
            "content" to content, "force_verify_image_resource" to forceVerifyImageResource
        )
    )
    keyboard?.let { body["keyboard"] = it.payload() }
    return sendPayload(body, sourceId, sourceType, reference, reply)
}

/**
 * 撤回机器人发送的消息，平台负责校验撤回时限及权限
 * @param messageId 需要撤回的机器人消息 ID
 * @param sourceId 目标用户或群 OpenID，默认使用当前会话
 * @param sourceType 目标会话类型，仅支持 PRIVATE 和 GROUP
 * @return 平台原始 JSON 响应
 */
@Capability(
    id = "qq.recallMessage", name = "撤回机器人消息",
    desc = "撤回目标会话中机器人发送的消息，平台校验时限和权限", outputSchema = QQCapabilityOutputs.ACTION
)
@CapabilityParam(name = "messageId", desc = "要撤回的机器人消息 ID")
@CapabilityParam(name = "sourceId", desc = "目标用户或群的 OpenID，默认使用当前会话。普通成员只能在当前会话中发送")
@CapabilityParam(name = "sourceType", desc = "默认使用当前会话类型，可选 PRIVATE 或 GROUP")
suspend fun QQBotApi.recallMessage(
    messageId: String,
    sourceId: String = receiveMessage.source.id,
    sourceType: SourceTypeEnum = receiveMessage.source.type,
): JsonNode {
    require(messageId.isNotBlank()) { "消息 ID 不能为空" }
    return apiRequest(
        "${targetPath(sourceId, sourceType)}/messages/${messageId.encodeURLPathPart()}",
        method = HttpMethod.Delete
    )
}

/**
 * 发送文本，可显式指定主动消息或互动召回
 * @param content 非空文本正文
 * @param sourceId 目标用户或群 OpenID，默认使用当前会话
 * @param sourceType 目标会话类型，仅支持 PRIVATE 和 GROUP
 * @param reply 回复模式，默认沿用当前消息或事件
 * @return 平台原始 JSON 响应
 */
@Capability(
    id = "qq.sendText", name = "发送文本",
    desc = "发送文本，支持主动发送和互动召回", outputSchema = QQCapabilityOutputs.MESSAGE
)
@CapabilityParam(name = "content", desc = "消息正文，媒体消息可省略，默认为空字符串")
@CapabilityParam(name = "sourceId", desc = "目标用户或群的 OpenID，默认使用当前会话。普通成员只能在当前会话中发送")
@CapabilityParam(name = "sourceType", desc = "默认使用当前会话类型，可选 PRIVATE 或 GROUP")
@CapabilityParam(name = "reply", desc = "回复模式默认为 auto，指定的消息或事件 ID 必须来自当前可信上下文")
suspend fun QQBotApi.sendText(
    content: String,
    sourceId: String = receiveMessage.source.id,
    sourceType: SourceTypeEnum = receiveMessage.source.type,
    reply: QQReply = QQReply.Auto,
): JsonNode {
    require(content.isNotBlank()) { "文本不能为空" }
    return sendPayload(mapOf("msg_type" to 0, "content" to content), sourceId, sourceType, false, reply)
}

/**
 * 展示单聊输入状态，持续时间为 1 至 60 秒
 * @param seconds 输入状态持续秒数，范围 1 至 60，默认 30
 * @param sourceId 目标用户 OpenID，群聊上下文中必须显式指定
 * @param reply 回复模式，默认沿用当前消息或事件
 * @return 平台原始 JSON 响应
 */
@Capability(
    id = "qq.sendTyping", name = "展示输入状态",
    desc = "在私聊中显示正在输入的状态", outputSchema = QQCapabilityOutputs.MESSAGE
)
@CapabilityParam(name = "seconds", desc = "输入状态持续 1 至 60 秒，默认 30 秒")
@CapabilityParam(name = "sourceId", desc = "目标用户或群的 OpenID，默认使用当前会话。普通成员只能在当前会话中发送")
@CapabilityParam(name = "reply", desc = "回复模式默认为 auto，指定的消息或事件 ID 必须来自当前可信上下文")
suspend fun QQBotApi.sendTyping(
    seconds: Int = 30,
    sourceId: String = receiveMessage.source.id,
    reply: QQReply = QQReply.Auto,
): JsonNode {
    require(seconds in 1..60) { "输入状态持续时间必须为 1 至 60 秒" }
    require(receiveMessage.private() || sourceId != receiveMessage.source.id) { "输入状态仅支持单聊，请指定用户 OpenID" }
    return sendPayload(
        mapOf(
            "msg_type" to 6, "input_notify" to mapOf(
                "input_type" to 1, "input_second" to seconds
            )
        ), sourceId, SourceTypeEnum.PRIVATE, false, reply
    )
}

/**
 * 发送图文卡片
 * @param card 图文卡片内容
 * @param sourceId 目标用户或群 OpenID，默认使用当前会话
 * @param sourceType 目标会话类型，仅支持 PRIVATE 和 GROUP
 * @param reply 回复模式，默认沿用当前消息或事件
 * @return 平台原始 JSON 响应
 */
@Capability(
    id = "qq.sendCard", name = "发送图文卡片",
    desc = "发送包含标题、摘要、跳转链接和封面的图文卡片", outputSchema = QQCapabilityOutputs.MESSAGE
)
@CapabilityParam(name = "card", desc = "图文卡片内容")
@CapabilityParam(name = "sourceId", desc = "目标用户或群的 OpenID，默认使用当前会话。普通成员只能在当前会话中发送")
@CapabilityParam(name = "sourceType", desc = "默认使用当前会话类型，可选 PRIVATE 或 GROUP")
@CapabilityParam(name = "reply", desc = "回复模式默认为 auto，指定的消息或事件 ID 必须来自当前可信上下文")
suspend fun QQBotApi.sendCard(
    card: com.blr19c.falowp.bot.adapter.qq.expand.model.QQCard,
    sourceId: String = receiveMessage.source.id,
    sourceType: SourceTypeEnum = receiveMessage.source.type,
    reply: QQReply = QQReply.Auto,
): JsonNode = sendPayload(mapOf("msg_type" to 8, "card" to card.payload()), sourceId, sourceType, false, reply)
