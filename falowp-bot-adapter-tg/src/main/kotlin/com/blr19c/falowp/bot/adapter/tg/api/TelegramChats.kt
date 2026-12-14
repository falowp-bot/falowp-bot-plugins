package com.blr19c.falowp.bot.adapter.tg.api

import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.databind.JsonNode

/**
 * 查询群组或频道的成员数量
 */
suspend fun TelegramClient.getChatMemberCount(chatId: Long): Long {
    return call("getChatMemberCount", mapOf("chat_id" to chatId)).asLong()
}

/**
 * 查询管理员及其平台权限
 */
suspend fun TelegramClient.getChatAdministrators(chatId: Long): List<JsonNode> {
    return call("getChatAdministrators", mapOf("chat_id" to chatId)).values().toList()
}

/**
 * 审批入群申请
 */
suspend fun TelegramClient.reviewJoinRequest(chatId: Long, userId: Long, approve: Boolean): Boolean {
    val method = if (approve) "approveChatJoinRequest" else "declineChatJoinRequest"
    return call(method, mapOf("chat_id" to chatId, "user_id" to userId)).asBoolean()
}

/**
 * 封禁成员，untilDate 使用 Unix 秒时间戳
 */
suspend fun TelegramClient.banChatMember(chatId: Long, userId: Long, untilDate: Long? = null): Boolean {
    val parameters = mapOf("chat_id" to chatId, "user_id" to userId, "until_date" to untilDate)
    return call("banChatMember", parameters).asBoolean()
}

/**
 * 仅解除已有封禁，避免移除仍在群内的成员
 */
suspend fun TelegramClient.unbanChatMember(chatId: Long, userId: Long): Boolean {
    val parameters = mapOf("chat_id" to chatId, "user_id" to userId, "only_if_banned" to true)
    return call("unbanChatMember", parameters).asBoolean()
}

/**
 * 设置群成员权限，使用 Bot API 的 ChatPermissions 字段
 */
suspend fun TelegramClient.restrictChatMember(
    chatId: Long,
    userId: Long,
    permissions: Map<String, Boolean>,
    untilDate: Long? = null
): Boolean {
    require(permissions.isNotEmpty()) { "必须指定成员权限" }
    val parameters = mapOf(
        "chat_id" to chatId, "user_id" to userId, "permissions" to permissions,
        "use_independent_chat_permissions" to true, "until_date" to untilDate
    )
    return call("restrictChatMember", parameters).asBoolean()
}

/**
 * 置顶消息，默认不发送通知
 */
suspend fun TelegramClient.pinChatMessage(chatId: Long, messageId: Long, silent: Boolean = true): Boolean {
    val parameters = mapOf("chat_id" to chatId, "message_id" to messageId, "disable_notification" to silent)
    return call("pinChatMessage", parameters).asBoolean()
}

/**
 * 取消指定消息的置顶
 */
suspend fun TelegramClient.unpinChatMessage(chatId: Long, messageId: Long): Boolean {
    return call("unpinChatMessage", mapOf("chat_id" to chatId, "message_id" to messageId)).asBoolean()
}

/**
 * Telegram 话题
 */
data class TelegramTopic(
    @param:JsonProperty("message_thread_id") val id: Long,
    val name: String
)

/**
 * 创建话题
 */
suspend fun TelegramClient.createForumTopic(chatId: Long, name: String): TelegramTopic {
    require(name.isNotBlank() && name.length <= 128) { "话题名称长度无效" }
    return call("createForumTopic", mapOf("chat_id" to chatId, "name" to name)).decode()
}

/**
 * 重命名话题
 */
suspend fun TelegramClient.editForumTopic(chatId: Long, threadId: Long, name: String): Boolean {
    require(name.isNotBlank() && name.length <= 128) { "话题名称长度无效" }
    val parameters = mapOf("chat_id" to chatId, "message_thread_id" to threadId, "name" to name)
    return call("editForumTopic", parameters).asBoolean()
}

/**
 * 关闭或重新开放话题
 */
suspend fun TelegramClient.setForumTopicClosed(chatId: Long, threadId: Long, closed: Boolean): Boolean {
    val method = if (closed) "closeForumTopic" else "reopenForumTopic"
    return call(method, mapOf("chat_id" to chatId, "message_thread_id" to threadId)).asBoolean()
}
