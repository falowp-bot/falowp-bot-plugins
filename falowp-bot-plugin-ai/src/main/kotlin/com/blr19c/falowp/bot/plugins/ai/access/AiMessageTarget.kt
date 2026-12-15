package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum

/**
 * 消息订阅范围。仅显式指定群聊时允许匹配全部群，调用目标始终取自实际消息
 */
internal data class AiMessageTarget(
    val adapterId: String,
    val botId: String,
    val sourceId: String,
    val sourceType: SourceTypeEnum?
) {
    init {
        require(sourceType == null || sourceType == SourceTypeEnum.GROUP || sourceType == SourceTypeEnum.PRIVATE) {
            "消息订阅只支持群聊和私聊"
        }
        require(sourceId != "*" || sourceType == SourceTypeEnum.GROUP) { "只有群聊订阅可以使用通配符" }
    }

    fun matches(target: BotTarget, type: SourceTypeEnum): Boolean {
        if (adapterId != target.adapterId || botId != target.botId) return false
        if (sourceType != null && sourceType != type) return false
        return sourceId == "*" || sourceId == target.sourceId
    }
}
