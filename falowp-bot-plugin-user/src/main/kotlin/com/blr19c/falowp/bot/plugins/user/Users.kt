package com.blr19c.falowp.bot.plugins.user

import com.blr19c.falowp.bot.plugins.user.model.*
import com.blr19c.falowp.bot.plugins.user.service.UserBanRepository
import com.blr19c.falowp.bot.plugins.user.service.UserRepository
import java.net.URI

/**
 * 用户资料查询和维护入口，所有数据库操作均为挂起方法
 */
@Suppress("unused")
object Users {

    /**
     * 查询当前会话中的禁用记录，用户无需预先同步资料
     */
    suspend fun isBanned(identity: UserIdentity, conversation: UserConversation): Boolean {
        return UserBanRepository.isBanned(identity, conversation)
    }

    /**
     * 根据适配器及平台用户标识查询资料，尚未观测到时返回 null
     */
    suspend fun find(identity: UserIdentity): User? {
        return UserRepository.find(identity)
    }

    /**
     * 根据插件内部用户标识查询资料
     */
    suspend fun get(id: String): User? {
        return UserRepository.get(id)
    }

    /**
     * 批量查询平台身份，最多200项，结果按输入顺序去重，忽略不存在的用户
     */
    suspend fun findAll(identities: List<UserIdentity>): List<User> {
        return UserRepository.findAll(identities)
    }

    /**
     * 分页查询已记录的用户资料，按内部用户标识升序排列
     *
     * @param adapterId 指定适配器，为 null 时查询全部适配器
     * @param after 上一页返回的 nextCursor，首次查询为 null
     * @param limit 每页条数，范围为1到200
     */
    suspend fun users(adapterId: String? = null, after: String? = null, limit: Int = 50): UserPage {
        return UserRepository.users(adapterId, after, limit)
    }

    /**
     * 根据内部用户标识查询指定会话中的资料，未记录会话用户时返回 null
     */
    suspend fun conversationUser(id: String, conversation: UserConversation): ConversationUser? {
        return UserRepository.conversationUser(id, conversation)
    }

    /**
     * 查询用户在指定会话中的资料，角色快照不能用于鉴权
     */
    suspend fun conversationUser(identity: UserIdentity, conversation: UserConversation): ConversationUser? {
        return UserRepository.conversationUser(identity, conversation)
    }

    /**
     * 分页查询已发言的会话用户，不代表平台完整成员列表
     *
     * @param conversation 完整会话标识
     * @param after 上一页返回的 nextCursor，首次查询为 null
     * @param limit 每页条数，范围为1到200
     */
    suspend fun conversationUsers(conversation: UserConversation, after: String? = null, limit: Int = 50): ConversationUserPage {
        return UserRepository.conversationUsers(conversation, after, limit)
    }

    /**
     * 更新已存在用户的基础资料，不创建用户、不修改会话角色或活跃时间
     * 后续消息同步仍可根据新观测更新资料
     *
     * @param id 插件内部用户标识
     * @param nickname 新昵称，null 保持原值，空字符串清除
     * @param avatarUrl 网络头像地址，null 保持原值，空字符串清除
     * @return 更新后的资料，用户不存在时返回 null
     */
    suspend fun update(id: String, nickname: String? = null, avatarUrl: String? = null): User? {
        require(nickname == null || nickname.length <= 256) { "昵称不能超过256个字符" }
        require(avatarUrl.isNullOrEmpty() || validAvatarUrl(avatarUrl)) { "头像必须是有效的HTTP或HTTPS地址" }
        return UserRepository.update(id, nickname, avatarUrl)
    }
}

/**
 * 校验头像地址的长度、HTTP或HTTPS协议及主机名
 */
internal fun validAvatarUrl(value: String): Boolean {
    if (value.length > 4096) return false
    return try {
        val uri = URI(value)
        uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}
