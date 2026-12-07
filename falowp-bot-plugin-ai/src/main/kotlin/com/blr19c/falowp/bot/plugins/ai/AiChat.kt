package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatClient
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatSession
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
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
class AiChat : PluginLifecycle {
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
    }), order = Int.MAX_VALUE, queueCapacity = 64, onSuccess = { AiMessageMode.record(receiveMessage) }, onOverFlow = {
        sendReply("AI等待队列已满,请稍后再试")
    }) {
        if (!chatEnabled() || !AiMessageMode.accepts(receiveMessage)) return@queueMessage
        val question = receiveMessage.content.message
        if (question.isBlank() && !AiResources.hasAttachments(receiveMessage)) return@queueMessage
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
                val resources = AiResources.prepare(receiveMessage)
                val answer = AiChatClient.run(this, session, resources)
                if (answer.isNotBlank()) {
                    sendReply(answer)
                    val history = resources.text + resources.attachments.joinToString("") { (val name, val id) ->
                        "\n[附件:$name,ID:$id]"
                    }
                    session.appendAnswer(history, answer)
                }
            } finally {
                permits.release()
            }
        }
    }

    override suspend fun onDisable() {
        AiMessageMode.clear("chat")
    }

    private fun chatEnabled(): Boolean {
        val settings = AiConfig.node("")
        val access = settings.path("access")
        return settings.path("chat").path("enabled").asBoolean(true) &&
                !access.path("http").path("enabled").asBoolean(false) &&
                !access.path("mcp").path("enabled").asBoolean(false)
    }

    init {
        if (chatEnabled()) chat.register()
    }
}
