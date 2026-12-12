package com.blr19c.falowp.bot.plugins.user.database

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestamp

/**
 * 会话禁用名单，允许禁用尚未发过消息的用户
 */
internal object UserBanTable : Table("plugin_user_ban") {

    /**
     * 完整会话标识和平台身份的摘要
     */
    val conversationKey = varchar("conversation_key", 64)
    val identityKey = varchar("identity_key", 64)

    val adapterId = varchar("adapter_id", 128)
    val botId = varchar("bot_id", 128)
    val sourceType = varchar("source_type", 16)
    val sourceId = varchar("source_id", 128)
    val platformUserId = varchar("platform_user_id", 128)

    /**
     * 执行禁用的管理员及操作时间
     */
    val operatorId = varchar("operator_id", 128)
    val bannedAt = timestamp("banned_at")

    override val primaryKey = PrimaryKey(conversationKey, identityKey)
}
