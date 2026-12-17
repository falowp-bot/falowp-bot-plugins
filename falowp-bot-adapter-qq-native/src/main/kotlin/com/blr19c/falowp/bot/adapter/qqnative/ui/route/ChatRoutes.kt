package com.blr19c.falowp.bot.adapter.qqnative.ui.route

import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.chat.*
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.jsonBody
import io.ktor.server.response.*
import io.ktor.server.routing.*

/**
 * 联系人、入群申请和会话操作
 */
internal fun Route.chatRoutes(sessions: ConsoleSessions, status: () -> QQNativeStatus) {
    get("/api/contacts/{kind}") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) {
            val kind = parameters["kind"]
            require(kind == "groups" || kind == "friends")
            val current = status()
            require(current.accountId != null && current.accountId == request.headers[ConsoleHeaders.ACCOUNT])
            val scope = sessions.permissions(this)
            respond(current.contacts(kind == "groups").filter { scope.permits(current.accountId, kind, it.id) })
        }
    }
    get("/api/requests/{kind}") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) {
            val operation = when (parameters["kind"]) {
                "friends" -> "pending_friend_requests"
                "groups" -> "pending_group_requests"
                else -> throw IllegalArgumentException()
            }
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            respond(account.extensionCall(operation, emptyMap()))
        }
    }
    get("/api/chats") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) {
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            val scope = sessions.permissions(this)
            respond(account.chats.recent().filter {
                scope.permits(account.id, it.path("kind").asString(""), it.path("id").asString(""))
            })
        }
    }
    post("/api/chats/messages") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) {
            val body = jsonBody(1024)
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            checkChat(sessions, body.chatTarget())
            respond(account.messagesForChat(body))
        }
    }
    post("/api/chats/media") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) {
            val body = jsonBody(1024)
            val account = status().chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            checkChat(sessions, body.chatTarget())
            respondChatMedia(account, body, sessions)
        }
    }
    post("/api/chats/upload") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) { uploadChatMedia(status, sessions) }
    }
    post("/api/chats/send") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) {
            val body = jsonBody(16 * 1024)
            val target = body.chatTarget()
            checkChat(sessions, target)
            val current = status()
            current.chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
            val reply = if (body.has("reply")) body.messageId("reply") else null
            sendChat(current, sessions, target, current.chatParts(body, target), reply)
        }
    }
    post("/api/chats/action") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) { chatAction(status(), sessions, jsonBody(2048)) }
    }
    post("/api/chats/history") {
        call.consoleRequest(sessions, ConsoleRole.OWNER) { manageHistory(status(), sessions, jsonBody(8192)) }
    }
    post("/api/chats/group") {
        call.consoleRequest(sessions, ConsoleRole.CHAT) { groupDetails(status(), sessions, jsonBody(4096)) }
    }
}
