package com.blr19c.falowp.bot.plugins.user.model

/**
 * 用户资料分页结果，按内部用户标识升序排列
 *
 * @param users 当前页的用户资料
 * @param nextCursor 下一页游标，为 null 时已经读完
 */
data class UserPage(val users: List<User>, val nextCursor: String?)
