package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatClient
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatRequests
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatResult
import com.blr19c.falowp.bot.plugins.ai.chat.AiChatSession
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.system.listener.hooks.HelpEventHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import com.blr19c.falowp.bot.system.plugin.message.message
import com.blr19c.falowp.bot.system.pluginText

/**
 * 内置 AI 聊天
 */
@Plugin(
    name = "AI",
    tag = "聊天",
    desc = "在群聊或私聊中向 AI 提问",
    helpRegex = """(?i)AI\s*(?:聊天|对话|问答)|智能问答"""
)
class AiChat : PluginLifecycle, HelpProvider {
    override val help
        get() = help(accent = 0x4856BA) {
            val mode = AiConfig.mode()
            hero("AI 聊天", "发送问题，也可以附上需要分析的内容")
            section("如何提问") {
                item("私聊", "直接发送问题。")
                item("群聊", if (mode == "all") "直接发送问题。" else "先 @机器人，再输入问题。")
                if (mode == "mention_followup") {
                    item("连续对话", "同一人在同一群内可在 ${AiConfig.followUpSeconds()} 秒内直接追问，每次接收后重新计时。")
                }
            }
            section("可以这样问") {
                code("帮我把这段通知整理成三条要点")
                text("单条提问最多 $MAX_QUESTION_LENGTH 个字符，较长的内容请分段发送。")
            }
        }

    private val visibility = beforeHook<HelpEventHook> { event ->
        if (!chatEnabled()) event.pluginInfo = event.pluginInfo.filterNot { it.instance === this@AiChat }
    }

    private val requests = AiChatRequests()

    //使用框架普通消息入口,任务仍由PluginRuntime跟踪和取消
    private val chat = message(match = MessageMatch(customBlock = { message ->
        chatEnabled() && AiMessageMode.accepts(message)
    }), order = Int.MAX_VALUE) {
        if (!chatEnabled()) return@message
        val question = receiveMessage.content.message
        if (question.isBlank() && !AiResources.hasAttachments(receiveMessage)) return@message
        if (question.length > MAX_QUESTION_LENGTH) {
            sendReplyIfNotBlank(pluginText("tooLong", "limit" to MAX_QUESTION_LENGTH))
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
        if (!accepted) sendReplyIfNotBlank(pluginText("queueFull"))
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

    private companion object {
        const val MAX_QUESTION_LENGTH = 32000
    }

    init {
        visibility.register()
        chat.register()
    }
}
