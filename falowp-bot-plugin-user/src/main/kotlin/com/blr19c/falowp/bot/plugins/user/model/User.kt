package com.blr19c.falowp.bot.plugins.user.model

import java.time.Instant

/**
 * 用户基础资料
 *
 * @param id 插件内稳定的用户标识
 * @param identity 平台身份
 * @param nickname 最近从消息中取得的非空昵称，可能为群名片
 * @param avatarUrl 最近观测到的网络头像地址
 * @param firstSeen 首次发现时间
 * @param lastActive 最近一次保存的发言时间，自动同步存在配置的更新间隔
 */
data class User(
    val id: String,
    val identity: UserIdentity,
    val nickname: String,
    val avatarUrl: String?,
    val firstSeen: Instant,
    val lastActive: Instant
)
