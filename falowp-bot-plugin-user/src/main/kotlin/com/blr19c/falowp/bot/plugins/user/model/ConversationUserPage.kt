package com.blr19c.falowp.bot.plugins.user.model

/**
 * 会话用户分页结果，按内部用户标识升序排列
 *
 * @param conversationUsers 当前页的已观测成员
 * @param nextCursor 下一页游标，为 null 时已经读完
 */
data class ConversationUserPage(val conversationUsers: List<ConversationUser>, val nextCursor: String?)
