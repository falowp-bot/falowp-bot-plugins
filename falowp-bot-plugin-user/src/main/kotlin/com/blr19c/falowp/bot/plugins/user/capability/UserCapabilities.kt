package com.blr19c.falowp.bot.plugins.user.capability

import com.blr19c.falowp.bot.plugins.user.*
import com.blr19c.falowp.bot.plugins.user.model.*
import com.blr19c.falowp.bot.plugins.user.service.UserBanRepository
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle

/**
 * 会话查询可以使用服务指定的目标，涉及操作人时必须使用消息上下文
 */
@CapabilityCategory("用户管理")
abstract class UserCapabilities : PluginLifecycle {
    private suspend fun CapabilityContext.current() = resolveConversationBotApi(UserAccess::class).receiveMessage

    private fun ReceiveMessage.conversation() = requireNotNull(userConversationOrNull()) { "当前来源不支持用户管理" }

    @Capability(
        id = "user.self", name = "查询本人资料", desc = "返回当前消息发送者在本会话中的资料", readOnly = true, requiresMessage = true
    )
    suspend fun CapabilityContext.self(): MemberInfo? =
        resolveMessageBotApi(UserAccess::class).conversationUser()?.info()

    @Capability(
        id = "user.find", name = "查询会话用户",
        auth = ApiAuth.MANAGER, readOnly = true, requiresTarget = true
    )
    suspend fun CapabilityContext.find(@CapabilityParam("当前会话中的平台用户 ID") userId: String): MemberInfo? {
        val conversation = current().conversation()
        return Users.conversationUser(UserIdentity(conversation.adapterId, userId), conversation)?.info()
    }

    @Capability(
        id = "user.members", name = "分页查询会话用户", desc = "仅包含本会话已经记录的发言用户",
        auth = ApiAuth.MANAGER, readOnly = true, requiresTarget = true
    )
    suspend fun CapabilityContext.members(after: String? = null, limit: Int = 50): MemberPage {
        (val conversationUsers, val nextCursor) = Users.conversationUsers(current().conversation(), after, limit)
        return MemberPage(conversationUsers.map { it.info() }, nextCursor)
    }

    @Capability(
        id = "user.isBanned", name = "查询当前会话禁用记录",
        auth = ApiAuth.MANAGER, readOnly = true, requiresTarget = true
    )
    suspend fun CapabilityContext.isBanned(userId: String): Boolean {
        val conversation = current().conversation()
        return Users.isBanned(UserIdentity(conversation.adapterId, userId), conversation)
    }

    @Capability(
        id = "user.ban", name = "禁用当前会话中提及的用户", desc = "实际新增禁用记录时返回 true",
        auth = ApiAuth.ADMINISTRATOR, requiresMessage = true
    )
    suspend fun CapabilityContext.ban(userId: String): Boolean =
        resolveMessageBotApi(UserAccess::class).receiveMessage.changeBan(userId, true)

    @Capability(
        id = "user.unban", name = "解除当前会话用户禁用", desc = "实际移除禁用记录时返回 true",
        auth = ApiAuth.ADMINISTRATOR, requiresMessage = true
    )
    suspend fun CapabilityContext.unban(userId: String): Boolean =
        resolveMessageBotApi(UserAccess::class).receiveMessage.changeBan(userId, false)

    private suspend fun ReceiveMessage.changeBan(userId: String, banned: Boolean): Boolean {
        val conversation = conversation()
        val operator = requireNotNull(userIdentityOrNull())
        require(userId != self.id) { "不能操作机器人自身" }
        if (banned) {
            val target = requireNotNull(content.at.singleOrNull { it.id == userId }) { "请在当前消息中明确提及要禁用的用户" }
            require(userId != operator.platformUserId && target.auth != ApiAuth.ADMINISTRATOR) { "不能禁用本人或超级管理员" }
        }
        val user = UserIdentity(conversation.adapterId, userId)
        return UserBanRepository.update(conversation, operator, listOf(user), banned).isNotEmpty()
    }

    override suspend fun onEnable() = UserAuthorization.register()
    override suspend fun onDisable() = UserAuthorization.unregister()
}

/**
 * 只展示本会话的昵称、角色快照和活动时间,不披露其他会话的发言信息
 */
data class MemberInfo(
    val userId: String, val nickname: String, val avatarUrl: String?, val observedRole: ApiAuth,
    val firstSeen: String, val lastActive: String
)

data class MemberPage(val members: List<MemberInfo>, val nextCursor: String?)

private fun ConversationUser.info() = MemberInfo(
    user.identity.platformUserId, nickname, user.avatarUrl, observedRole, firstSeen.toString(), lastActive.toString()
)
