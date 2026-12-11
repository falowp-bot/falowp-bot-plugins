package com.blr19c.falowp.bot.plugins.user.model

import com.blr19c.falowp.bot.system.api.SourceTypeEnum

/**
 * 用户所在会话，按适配器、机器人账号、类型和来源隔离
 *
 * @param adapterId 接收消息中的适配器标识
 * @param botId 机器人账号
 * @param sourceType 群聊或私聊
 * @param sourceId 群号或私聊来源标识
 */
data class UserConversation(
    val adapterId: String,
    val botId: String,
    val sourceType: SourceTypeEnum,
    val sourceId: String
) {
    init {
        require(listOf(adapterId, botId, sourceId).all { it.isNotBlank() && it.length <= 128 }) {
            "会话标识不能为空或超过128个字符"
        }
        require(sourceType == SourceTypeEnum.GROUP || sourceType == SourceTypeEnum.PRIVATE) { "仅支持群聊和私聊" }
    }
}
