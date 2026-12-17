package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.RecordResult
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import tools.jackson.databind.JsonNode

/**
 * 清理操作只接受当前登录账号的单个会话，原生记录和适配器原文分别确认
 */
internal suspend fun ApplicationCall.manageHistory(current: QQNativeStatus, sessions: ConsoleSessions, body: JsonNode) {
    val target = body.chatTarget()
    val account = current.chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
    checkChat(sessions, target)
    require(body.path("confirmed").isBoolean && body.path("confirmed").asBoolean())
    val action = body.text("action")
    val label = when (action) {
        "delete" -> "删除 NTQQ 消息记录"
        "clear" -> "清空 NTQQ 会话记录"
        "archive" -> "清理适配器消息原文"
        else -> throw IllegalArgumentException()
    }
    audit(label, "${account.id} · ${target.label()}")
    val verified = sessions.verifyOwner(this, body.path("password").asString(""))
    if (verified != HttpStatusCode.NoContent) return respond(verified)
    val authorize = {
        if (!sessions.verified(this)) throw SecurityException()
        checkChat(sessions, target)
    }
    if (action == "archive") {
        account.chats.clearOriginals(target, authorize)
        return respond(HttpStatusCode.NoContent)
    }
    val clear = action == "clear"
    val id = body.messageId(if (clear) "latest" else "message")
    require((id.toLongOrNull() ?: 0L) != 0L)
    val result = account.chats.deleteRecords(target, id, clear, authorize)
    respond(when (result) {
        RecordResult.REMOVED -> HttpStatusCode.NoContent
        RecordResult.CHANGED -> HttpStatusCode.Conflict
        RecordResult.UNSUPPORTED -> HttpStatusCode.NotImplemented
        RecordResult.UNCONFIRMED -> HttpStatusCode.BadGateway
    })
}
