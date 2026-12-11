package com.blr19c.falowp.bot.plugins.user.database

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestamp

/**
 * 通过发言记录的会话用户资料表
 */
internal object ConversationUserTable : Table("plugin_conversation_user") {

    /**
     * 完整会话标识摘要
     */
    val conversationKey = varchar("conversation_key", 64)

    /**
     * 关联的内部用户标识
     */
    val userId = reference("user_id", UserTable.id)

    /**
     * 适配器标识
     */
    val adapterId = varchar("adapter_id", 128)

    /**
     * 机器人账号
     */
    val botId = varchar("bot_id", 128)

    /**
     * 会话类型
     */
    val sourceType = varchar("source_type", 16)

    /**
     * 群号或私聊来源标识
     */
    val sourceId = varchar("source_id", 128)

    /**
     * 会话内最近观测的昵称
     */
    val nickname = varchar("nickname", 256)

    /**
     * 角色快照，仅用于资料展示
     */
    val observedRole = varchar("observed_role", 32)

    /**
     * 首次在会话中发现的时间
     */
    val firstSeen = timestamp("first_seen")

    /**
     * 最近保存的会话发言时间
     */
    val lastActive = timestamp("last_active")

    override val primaryKey = PrimaryKey(conversationKey, userId)
}
