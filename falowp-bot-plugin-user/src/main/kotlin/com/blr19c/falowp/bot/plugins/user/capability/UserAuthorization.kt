package com.blr19c.falowp.bot.plugins.user.capability

import com.blr19c.falowp.bot.plugins.user.*
import com.blr19c.falowp.bot.system.capability.core.*
import tools.jackson.databind.JsonNode

/**
 * 只在执行时查询数据库,工具列表不执行阻塞查询
 */
internal object UserAuthorization : CapabilityAuthorizer {
    private const val ID = "user.conversation"

    fun register() = CapabilityAuthorization.register(ID, this, UserAccess::class)

    fun unregister() {
        CapabilityAuthorization.unregister(ID, this)
        //显式停用用户管理时解除新调用的默认要求,已绑定的任务仍由system拒绝
        CapabilityAuthorization.removeRequirement(ID)
    }

    override suspend fun check(context: CapabilityContext, info: CapabilityInfo, input: JsonNode) {
        (val identity, val botApi, val target, val message) = context
        val hasMessage = if (target == null) botApi != null else message != null
        if (!hasMessage && identity.type == CapabilityIdentity.Type.SERVICE) return
        val received = context.resolveMessageBotApi(UserAccess::class).receiveMessage
        if (identity.type == CapabilityIdentity.Type.USER && identity.domain != received.adapter.id) {
            throw SecurityException("用户身份与消息平台不符")
        }
        if (received.userIdentityOrNull() == null || received.userConversationOrNull() == null) {
            throw SecurityException("无法确定用户所属会话")
        }
        if (received.isBanned()) throw SecurityException("该用户已在当前会话中禁用")
    }
}
