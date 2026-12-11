package com.blr19c.falowp.bot.plugins.ai.message

import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.ReceiveMessage

/**
 * 将消息来源解析为唯一的机器人运行目标,内置聊天和外部接入共用
 */
internal object AiMessageTargets {
    fun resolve(message: ReceiveMessage): BotTarget {
        val bot = AdapterApplication.botInfos().singleOrNull {
            it["botId"] == message.self.id &&
                    message.adapter.id in setOf(it["messageAdapterId"], it["adapterId"])
        } ?: throw IllegalArgumentException("无法确定消息所属机器人")
        return BotTarget(bot.getValue("adapterId"), message.self.id, message.source.id)
    }

}
