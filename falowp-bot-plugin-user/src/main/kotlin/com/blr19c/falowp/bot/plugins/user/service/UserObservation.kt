package com.blr19c.falowp.bot.plugins.user.service

import com.blr19c.falowp.bot.plugins.user.model.UserConversation
import com.blr19c.falowp.bot.plugins.user.model.UserIdentity
import com.blr19c.falowp.bot.system.api.ApiAuth
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat

/**
 * 单次发言的用户及会话资料快照
 */
internal data class UserObservation(
    val identity: UserIdentity,
    val conversation: UserConversation,
    val nickname: String,
    val avatarUrl: String?,
    val role: ApiAuth,
    val time: Instant
) {
    init {
        require(identity.adapterId == conversation.adapterId) { "用户与会话必须属于同一适配器" }
    }
}

/**
 * 对带长度前缀的标识生成摘要，避免分隔符歧义和数据库大小写规则影响身份
 */
internal fun userKey(vararg values: String): String {
    val input = values.joinToString("") { "${it.length}:$it" }
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8)))
}

/**
 * 生成平台身份的唯一键
 */
internal fun UserIdentity.key(): String {
    return userKey(adapterId, platformUserId)
}

/**
 * 生成包含机器人账号和会话类型的唯一键
 */
internal fun UserConversation.key(): String {
    return userKey(adapterId, botId, sourceType.name, sourceId)
}
