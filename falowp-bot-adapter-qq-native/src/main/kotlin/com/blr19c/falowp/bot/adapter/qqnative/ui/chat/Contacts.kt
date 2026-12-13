package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.getFriendList
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.getGroupList
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus

/**
 * 只返回管理台需要的展示字段，不发送原始联系人资料和运行配置
 */
internal data class Contact(val id: String, val name: String, val members: Long? = null, val remark: String? = null)

/**
 * 读取好友或群聊的展示信息
 */
internal suspend fun QQNativeStatus.contacts(groups: Boolean): List<Contact> {
    val api = consoleApi()
    return if (groups) api.getGroupList(false).map { (val groupId, val groupName, val memberCount) ->
        Contact(groupId, groupName, memberCount)
    } else api.getFriendList(false).map { (val userId, val nickname, val remark) ->
        Contact(userId, nickname, remark = remark?.takeIf { it.isNotBlank() })
    }
}
