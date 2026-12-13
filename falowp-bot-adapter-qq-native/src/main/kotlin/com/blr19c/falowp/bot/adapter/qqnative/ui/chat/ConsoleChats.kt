package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.getGroupMemberList
import com.blr19c.falowp.bot.adapter.qqnative.core.QQNativeAccount
import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeOutgoingPart
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import tools.jackson.databind.JsonNode

internal fun QQNativeStatus.chatAccount(expected: String?): QQNativeAccount {
    if (phase != QQNativeSessionPhase.ONLINE || expected == null || expected != accountId) throw SecurityException()
    return QQNativeApplication.client.account(expected)
}

internal fun JsonNode.chatTarget(): QQNativeConversation {
    require(path("id").isString)
    return chatTarget(path("kind").asString(""), path("id").asString())
}

internal fun chatTarget(kind: String?, id: String?): QQNativeConversation {
    require(id != null && id.matches(Regex("[1-9][0-9]{0,18}")))
    return when (kind) {
        "groups" -> QQNativeConversation.Group(id)
        "friends" -> QQNativeConversation.Private(id)
        else -> throw IllegalArgumentException("无效的会话类型")
    }
}

internal fun JsonNode.chatText(): String {
    val text = path("text").asString("")
    require(path("text").isString && text.isNotBlank() && text.length <= 2000 && '\u0000' !in text)
    return text
}

internal suspend fun QQNativeAccount.messagesForChat(body: JsonNode): JsonNode {
    val target = body.chatTarget()
    val before = body.path("before").asString("0")
    require(before.matches(Regex("-?[0-9]{1,20}")))
    return chats.messages(target, before)
}

internal fun JsonNode.messageId(field: String): String {
    val value = path(field)
    require(value.isString && value.asString().matches(Regex("-?[0-9]{1,20}")))
    return value.asString()
}

internal suspend fun QQNativeStatus.chatParts(
    body: JsonNode, target: QQNativeConversation
): List<QQNativeOutgoingPart> {
    val text = body.chatText()
    val mention = body.get("mention") ?: return listOf(QQNativeOutgoingPart.Text(text))
    require(target is QQNativeConversation.Group && mention.isString)
    val id = mention.asString()
    require(id.matches(Regex("[1-9][0-9]{0,18}")))
    if (consoleApi().getGroupMemberList(target.id, false).none { it.userId == id }) throw SecurityException()
    return listOf(QQNativeOutgoingPart.Mention(id), QQNativeOutgoingPart.Text(" $text"))
}

internal fun QQNativeConversation.label() = if (this is QQNativeConversation.Group) "群聊 $id" else "私聊 $id"
