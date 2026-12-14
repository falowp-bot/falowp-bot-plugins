package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.*
import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import tools.jackson.databind.JsonNode

private suspend fun QQNativeStatus.checkPeer(target: QQNativeConversation) {
    if (contacts(target is QQNativeConversation.Group).none { it.id == target.id }) throw SecurityException()
}

/**
 * 转发分别检查来源和接收方。撤回只允许当前QQ自己的消息
 */
internal suspend fun ApplicationCall.chatAction(current: QQNativeStatus, sessions: ConsoleSessions, body: JsonNode) {
    val target = body.chatTarget()
    checkChat(sessions, target)
    val account = current.chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
    val args = mutableMapOf<String, Any?>("target" to target.id, "group" to (target is QQNativeConversation.Group))
    val action = body.path("action").asString("")
    if (action == "read") {
        current.checkPeer(target)
        audit("标为已读", target.label())
    } else {
        val message = body.messageId("message")
        account.chats.reference(target, message, ownOnly = action == "recall")
        args["message_id"] = message
    }
    val operation = when (action) {
        "read" -> "mark_msg_as_read"
        "recall" -> {
            audit("撤回消息", target.label())
            "delete_msg"
        }
        "forward" -> {
            val to = body.path("to").chatTarget()
            checkChat(sessions, to)
            current.checkPeer(to)
            audit("转发消息", target.label() + " → " + to.label())
            args["to"] = to.id
            args["to_group"] = to is QQNativeConversation.Group
            "forward_single_msg"
        }
        "reaction" -> {
            val emoji = body.path("emoji").asString("")
            require(emoji.matches(Regex("[0-9]{1,8}")) && body.path("set").isBoolean)
            audit("消息回应", target.label())
            args["emoji_id"] = emoji
            args["set"] = body.path("set").asBoolean()
            "set_msg_emoji_like"
        }
        else -> throw IllegalArgumentException()
    }
    if (!sessions.valid(this)) throw SecurityException()
    check(account.extensionCall(operation, args).isNull)
    respond(HttpStatusCode.NoContent)
}

internal suspend fun ApplicationCall.groupDetails(current: QQNativeStatus, sessions: ConsoleSessions, body: JsonNode) {
    val target = body.chatTarget()
    require(target is QQNativeConversation.Group)
    checkChat(sessions, target)
    current.chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
    current.checkPeer(target)
    val api = current.consoleApi()
    val data: Any = when (body.path("section").asString("")) {
        "members" -> api.getGroupMemberList(target.id, false).map { (val userId, val card, val nickname, val role) ->
            mapOf("id" to userId, "name" to card.orEmpty().ifBlank { nickname }, "role" to role)
        }
        "notices" -> api.getGroupNotice(target.id).map { (val senderId, val publishTime, val message) ->
            mapOf("sender" to senderId.toString(), "time" to publishTime, "text" to message.text)
        }
        "files" -> {
            val folder = body.path("folder").asString("")
            val start = body.path("start").asInt(0)
            require(folder.length <= 256 && start >= 0)
            api.getGroupFiles(target.id, folder, start, 50)
        }
        "download" -> {
            val file = body.path("file").asString("")
            require(file.isNotBlank() && file.length <= 256)
            audit("下载群文件", target.label())
            mapOf("url" to api.getGroupFileUrl(file, target.id))
        }
        else -> throw IllegalArgumentException()
    }
    if (!sessions.valid(this)) throw SecurityException()
    respond(data)
}
