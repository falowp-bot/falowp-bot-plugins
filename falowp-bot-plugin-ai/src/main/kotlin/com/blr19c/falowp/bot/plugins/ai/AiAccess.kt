package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.access.AiAccessClients
import com.blr19c.falowp.bot.plugins.ai.access.AiExecutions
import com.blr19c.falowp.bot.plugins.ai.access.AiInvocations
import com.blr19c.falowp.bot.plugins.ai.access.http.AiAccessRoutes
import com.blr19c.falowp.bot.plugins.ai.access.mcp.AiMcp
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiAccessMessages
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.web.WebServer
import tools.jackson.databind.JsonNode

/**
 * 外部AI接入
 */
@Plugin(
    name = "AI接入",
    tag = "系统",
    desc = "通过 HTTP 或 MCP 接入外部 AI 客户端",
    hidden = true,
    helpRegex = """(?i)(?:外部\s*)?AI\s*接入|MCP\s*接入"""
)
class AiAccess : PluginLifecycle, HelpProvider {
    override val help
        get() = help {
            val access = settings()
            hero("AI 接入", "外部客户端的接入状态和消息订阅")
            section("外部 AI 接入") {
                for (protocol in listOf("http", "mcp")) {
                    val enabled = access.path(protocol).path("enabled").asBoolean(false)
                    item(protocol.uppercase(), if (enabled) "已启用" else "未启用")
                }
            }
            note("消息订阅通过 HTTP 传递，接收范围取决于客户端的订阅目标和消息模式。")
        }

    private val routes = AiAccessRoutes()

    init {
        AiAccessClients.validate()
        AiAccessMessages.configure()
        WebServer.registerRoute { routes.install(route) }
    }

    override suspend fun onDisable() {
        AiMcp.clear()
        AiExecutions.cancelAll()
        AiInvocations.clear()
        AiMessageMode.clear("ai:external:")
    }

    companion object {
        internal fun settings(): JsonNode = AiConfig.access()
    }
}
