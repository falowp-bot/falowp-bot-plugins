package com.blr19c.falowp.bot.plugins.user.model

import com.blr19c.falowp.bot.system.api.ApiAuth
import java.time.Instant

/**
 * 已观测到的会话用户，不代表平台的完整成员名单
 *
 * @param user 用户基础资料
 * @param conversation 所属会话
 * @param nickname 在该会话中最近观测到的昵称
 * @param observedRole 最近一次发言携带的角色，仅用于资料展示，不能用于权限判断
 * @param firstSeen 首次在该会话发现的时间
 * @param lastActive 最近一次保存的会话发言时间
 */
data class ConversationUser(
    val user: User,
    val conversation: UserConversation,
    val nickname: String,
    val observedRole: ApiAuth,
    val firstSeen: Instant,
    val lastActive: Instant
)
