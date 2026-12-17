package com.blr19c.falowp.bot.plugins.bili.plugin

import com.blr19c.falowp.bot.plugins.bili.capability.biliCapabilities
import com.blr19c.falowp.bot.plugins.bili.plugin.message.biliMessages
import com.blr19c.falowp.bot.plugins.bili.plugin.task.biliTasks
import com.blr19c.falowp.bot.system.listener.hooks.HelpEventHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginRegister
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.registerAll
import com.blr19c.falowp.bot.system.plugin.unregisterAll

/**
 * B站插件入口，只有启用业务功能时才创建客户端、消息和定时任务
 */
@Plugin(
    name = "B站订阅",
    tag = "订阅",
    desc = "管理 B 站账号和当前会话的订阅",
    helpRegex = """(?i)(?:B\s*站|哔哩哔哩|bilibili)(?:\s*订阅)?"""
)
class BiliPlugin : PluginLifecycle, HelpProvider {
    override val help
        get() = runtime?.config?.helpContent() ?: help { }

    private var runtime: BiliRuntime? = null
    private var registrations = emptyList<PluginRegister>()

    init {
        initialize()
    }

    private fun initialize() {
        if (registrations.isNotEmpty()) return
        val config = BiliPluginConfig.load()
        if (!config.enabled) {
            // 仅 API 模式下，目录和详情都不展示本插件
            val visibility = beforeHook<HelpEventHook> { event ->
                event.pluginInfo = event.pluginInfo.filterNot { it.instance === this@BiliPlugin }
            }
            visibility.register()
            registrations = listOf(visibility)
            return
        }
        val created = BiliRuntime(config)
        try {
            runtime = created
            val entries = buildList {
                addAll(biliMessages(created))
                addAll(biliTasks(created))
                addAll(biliCapabilities(created))
            }
            entries.registerAll()
            registrations = entries
        } catch (ex: Throwable) {
            runtime = null
            try {
                created.close()
            } catch (cleanup: Exception) {
                ex.addSuppressed(cleanup)
            }
            throw ex
        }
    }

    override suspend fun onEnable() {
        initialize()
    }

    override suspend fun onDisable() {
        try {
            registrations.unregisterAll()
        } finally {
            registrations = emptyList()
            val previous = runtime
            runtime = null
            previous?.close()
        }
    }
}
