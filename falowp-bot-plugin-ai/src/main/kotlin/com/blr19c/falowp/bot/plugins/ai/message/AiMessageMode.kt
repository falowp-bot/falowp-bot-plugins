package com.blr19c.falowp.bot.plugins.ai.message

import com.blr19c.falowp.bot.plugins.ai.AiRuntime
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 消息匹配只读会话状态,实际交给AI后才开启或延长群聊窗口
 */
internal object AiMessageMode {
    private data class Conversation(
        val scope: String,
        val adapter: String,
        val bot: String,
        val group: String,
        val user: String
    )

    private val conversations = ConcurrentHashMap<Conversation, Long>()

    fun accepts(message: ReceiveMessage, mode: String = AiConfig.mode(), scope: String = "chat"): Boolean =
        when (mode) {
            "all" -> true
            "mention" -> message.atMe()
            "mention_followup" -> mentioned(message) || message.group() &&
                    conversations[key(message, scope)]?.let { active(it) } == true

            else -> throw IllegalArgumentException("AI消息模式必须是all、mention或mention_followup")
        }

    fun mentioned(message: ReceiveMessage): Boolean = message.self.id.isNotBlank() &&
            message.content.at.any { it.id == message.self.id }

    fun record(message: ReceiveMessage, mode: String = AiConfig.mode(), scope: String = "chat") {
        if (mode != "mention_followup" || !message.group() || !accepts(message, mode, scope)) return
        AiRuntime.configure()
        val key = key(message, scope)
        if (conversations.size < 10000 || conversations.containsKey(key)) conversations[key] = System.nanoTime()
    }

    fun cleanUp() = conversations.entries.removeIf { !active(it.value) }
    fun clear(scope: String = "") {
        if (scope.isEmpty()) conversations.clear()
        else conversations.keys.removeIf { it.scope.startsWith(scope) }
    }

    private fun active(time: Long): Boolean =
        System.nanoTime() - time < TimeUnit.SECONDS.toNanos(AiConfig.followUpSeconds())

    private fun key(message: ReceiveMessage, scope: String) = Conversation(
        scope, message.adapter.id, message.self.id, message.source.id, message.sender.id
    )
}
