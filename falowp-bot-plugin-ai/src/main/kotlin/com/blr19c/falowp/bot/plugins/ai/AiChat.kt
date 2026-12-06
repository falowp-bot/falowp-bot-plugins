package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginManagement
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import com.blr19c.falowp.bot.system.plugin.message.queueMessage
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock

/**
 * ai聊天
 */
@Plugin(name = "AI", tag = "聊天", desc = "<p>按配置的消息范围进行AI聊天</p>")
class AiChat {
    private val sessions = Array(64) { Mutex() }
    private val permits = Semaphore(8)

    private val chat = queueMessage(match = MessageMatch(customBlock = { message ->
        if (!chatEnabled() || !AiMessageMode.accepts(message)) return@MessageMatch false
        //已有业务插件匹配时不进入AI队列,全消息监听器不影响聊天兜底
        PluginManagement.messagePluginInfos()
            .none { (val match, val terminateEvent, val originalClass, val pluginEnable) ->
                originalClass != AiChat::class && pluginEnable &&
                        (terminateEvent || match.regex != null) && match.checkMath(message)
            }
    }), order = Int.MAX_VALUE, queueCapacity = 64, onSuccess = {}, onOverFlow = {
        sendReply("AI等待队列已满,请稍后再试")
    }) {
        if (!chatEnabled() || !AiMessageMode.accepts(receiveMessage)) return@queueMessage
        val question = receiveMessage.content.message
        if (question.isBlank()) return@queueMessage
        require(question.length <= 32000) { "消息过长,请拆分后发送" }
        val id = AiCapabilities.identity(this)
        sessions[(id.hashCode() and Int.MAX_VALUE) % sessions.size].withLock {
            if (!chatEnabled() || !AiMessageMode.accepts(receiveMessage)) return@withLock
            val session = AiChatSession(id)
            if (!permits.tryAcquire()) {
                sendReply("AI正在处理其他请求,请稍后再试")
                return@withLock
            }
            try {
                val answer = AiChatClient.run(this, session, question)
                if (answer.isNotBlank()) {
                    sendReply(answer)
                    session.appendAnswer(question, answer)
                }
            } finally {
                permits.release()
            }
        }
    }

    private fun chatEnabled(): Boolean {
        val settings = config("bot.plugin.ai").toJsonNode()
        val access = settings.path("access")
        return settings.path("chat").path("enabled").asBoolean(true) &&
                !access.path("http").path("enabled").asBoolean(false) &&
                !access.path("mcp").path("enabled").asBoolean(false)
    }

    init {
        if (chatEnabled()) chat.register()
    }
}
