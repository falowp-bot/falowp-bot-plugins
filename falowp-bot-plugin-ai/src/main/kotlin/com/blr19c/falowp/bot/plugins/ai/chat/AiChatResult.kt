package com.blr19c.falowp.bot.plugins.ai.chat

/**
 * 本轮聊天结果,插件接管后不再生成或发送AI回复
 */
internal sealed interface AiChatResult {
    data class Answer(val text: String) : AiChatResult
    data object Replied : AiChatResult
    data class Handoff(val pluginName: String) : AiChatResult
}
