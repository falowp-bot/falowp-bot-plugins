package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.access.AiAccessClients
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessRoutes
import com.blr19c.falowp.bot.plugins.ai.access.AiMcp
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiAccessMessages
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.web.WebServer
import tools.jackson.databind.JsonNode

/**
 * 外部AI接入
 */
@Plugin(name = "AI接入", tag = "系统", hidden = true)
class AiAccess : PluginLifecycle {
    private val routes = AiAccessRoutes()

    init {
        AiAccessClients.configure()
        AiAccessMessages.configure()
        WebServer.registerRoute { routes.install(route) }
    }

    override suspend fun onDisable() {
        AiMcp.clear()
        routes.cancelPending()
        AiResources.clear()
        AiMessageMode.clear("ai:external:")
    }

    companion object {
        internal fun settings(): JsonNode = AiConfig.access()
    }
}
