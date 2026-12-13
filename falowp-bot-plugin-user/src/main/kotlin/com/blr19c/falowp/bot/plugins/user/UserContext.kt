package com.blr19c.falowp.bot.plugins.user

import com.blr19c.falowp.bot.plugins.user.model.ConversationUser
import com.blr19c.falowp.bot.plugins.user.model.User
import com.blr19c.falowp.bot.plugins.user.model.UserConversation
import com.blr19c.falowp.bot.plugins.user.model.UserIdentity
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SourceTypeEnum

/**
 * 查询当前消息发送者的已保存资料，系统事件或尚未记录时返回 null
 */
suspend fun BotApi.user(): User? {
    if (receiveMessage.userConversationOrNull() == null) return null
    val identity = receiveMessage.userIdentityOrNull() ?: return null
    return Users.find(identity)
}

/**
 * 查询当前发送者在当前会话中的已保存资料
 */
suspend fun BotApi.conversationUser(): ConversationUser? {
    val identity = receiveMessage.userIdentityOrNull() ?: return null
    val conversation = receiveMessage.userConversationOrNull() ?: return null
    return Users.conversationUser(identity, conversation)
}

/**
 * 提取平台身份，标识缺失或超长时返回 null
 */
internal fun ReceiveMessage.userIdentityOrNull(): UserIdentity? {
    if (listOf(adapter.id, sender.id).any { it.isBlank() || it.length > 128 }) return null
    return UserIdentity(adapter.id, sender.id)
}

/**
 * 提取群聊或私聊的会话标识，其他来源返回 null
 */
internal fun ReceiveMessage.userConversationOrNull(): UserConversation? {
    if (source.type != SourceTypeEnum.GROUP && source.type != SourceTypeEnum.PRIVATE) return null
    if (listOf(adapter.id, self.id, source.id).any { it.isBlank() || it.length > 128 }) return null
    return UserConversation(adapter.id, self.id, source.type, source.id)
}

/**
 * 消息分发、事件和能力执行使用同一份会话禁用记录
 */
internal suspend fun ReceiveMessage.isBanned(): Boolean {
    if (sender.id == self.id || sender.auth == ApiAuth.ADMINISTRATOR) return false
    val identity = userIdentityOrNull() ?: return false
    val conversation = userConversationOrNull() ?: return false
    return Users.isBanned(identity, conversation)
}
