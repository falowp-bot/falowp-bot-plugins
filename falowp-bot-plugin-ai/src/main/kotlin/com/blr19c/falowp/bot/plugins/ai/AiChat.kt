package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatClient
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatRequests
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatResult
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatSession
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import com.blr19c.falowp.bot.system.plugin.message.message

/**
 * ai聊天
 */
@Plugin(name = "AI", tag = "聊天", desc = "<p>按配置的消息范围进行AI聊天</p>")
class AiChat : PluginLifecycle {
    private val requests = AiChatRequests()

    //使用框架普通消息入口,任务仍由PluginRuntime跟踪和取消
    private val chat = message(match = MessageMatch(customBlock = { message ->
        chatEnabled() && AiMessageMode.accepts(message)
    }), order = Int.MAX_VALUE) {
        if (!chatEnabled()) return@message
        val question = receiveMessage.content.message
        if (question.isBlank() && !AiResources.hasAttachments(receiveMessage)) return@message
        if (question.length > 32000) {
            sendReply("消息过长,请拆分后发送")
            return@message
        }
        val id = AiCapabilities.identity(this)
        val accepted = requests.run(id, onAccepted = { AiMessageMode.record(receiveMessage) }) {
            //续聊窗口在接纳消息时判断,等待期间到期不丢弃已接纳的消息
            if (chatEnabled()) {
                val session = AiChatSession(id)
                val resources = AiResources.prepare(receiveMessage)
                val result = AiChatClient.run(this, session.messages(this), resources)
                val history = resources.text + resources.attachments.joinToString("") { (val name, val id) ->
                    "\n[附件:$name,ID:$id]"
                }
                when (result) {
                    is AiChatResult.Answer -> {
                        sendReply(result.text)
                        session.appendAnswer(history, result.text)
                    }

                    AiChatResult.Replied -> session.appendAnswer(history, "已通过机器人发送回复")
                    is AiChatResult.Handoff -> session.appendAnswer(history, "本轮已交给${result.pluginName}插件处理")
                }
            }
        }
        if (!accepted) sendReply("AI等待队列已满,请稍后再试")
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
        chat.register()
    }
}
