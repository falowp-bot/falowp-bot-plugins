package com.blr19c.falowp.bot.plugins.user.database

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestamp

/**
 * 用户基础资料表
 */
internal object UserTable : Table("plugin_user") {

    /**
     * 插件内部用户标识
     */
    val id = varchar("id", 36)

    /**
     * 适配器和平台用户标识的唯一摘要
     */
    val identityKey = varchar("identity_key", 64).uniqueIndex()

    /**
     * 适配器标识
     */
    val adapterId = varchar("adapter_id", 128)

    /**
     * 平台用户标识
     */
    val platformUserId = varchar("platform_user_id", 128)

    /**
     * 最近观测到的非空昵称
     */
    val nickname = varchar("nickname", 256)

    /**
     * 网络头像地址，允许尚未取得头像
     */
    val avatarUrl = varchar("avatar_url", 4096).nullable()

    /**
     * 首次发现时间
     */
    val firstSeen = timestamp("first_seen")

    /**
     * 最近保存的发言时间
     */
    val lastActive = timestamp("last_active")

    override val primaryKey = PrimaryKey(id)
}
