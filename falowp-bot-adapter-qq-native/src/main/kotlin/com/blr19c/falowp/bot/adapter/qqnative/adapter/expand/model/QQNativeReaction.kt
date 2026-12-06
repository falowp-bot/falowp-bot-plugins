package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

import com.blr19c.falowp.bot.system.api.ReceiveMessage

/**
 * 本次通知涉及的表情及数量，不表示消息的全部回应
 */
data class QQNativeReaction(
    /**
     * 本次通知涉及的表情
     */
    val emoji: ReceiveMessage.Emoji,

    /**
     * 本次通知对应的表情回应数量，不代表消息的全部回应
     */
    val count: Int
)
