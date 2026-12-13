package com.blr19c.falowp.bot.plugins.bili.plugin

import com.blr19c.falowp.bot.plugins.bili.capability.biliCapabilities
import com.blr19c.falowp.bot.plugins.bili.plugin.message.biliMessages
import com.blr19c.falowp.bot.plugins.bili.plugin.task.biliTasks
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginRegister

/**
 * B站插件入口,仅API模式下不创建客户端或注册器
 */
@Plugin(
    name = "B站订阅", tag = "订阅", desc = """
    <p>B站订阅 UID [动态|直播|全部] · 删除B站订阅 UID · 查看B站订阅</p>
    <p>管理员私聊发送 B站登录 · B站状态 · 重试B站推送</p>
    <p>支持动态、开播/下播推送及视频分享摘要</p>
"""
)
class BiliPlugin : PluginLifecycle {
    private var runtime: BiliRuntime? = null
    private var registrations = emptyList<PluginRegister>()

    init {
        initialize()
    }

    private fun initialize() {
        if (runtime != null) return
        val config = BiliPluginConfig.load()
        if (!config.enabled) return
        val created = BiliRuntime(config)
        try {
            runtime = created
            registrations = biliMessages(created) + biliTasks(created) + biliCapabilities(created)
            registrations.forEach { it.register() }
        } catch (ex: Throwable) {
            registrations.forEach { registration ->
                try {
                    registration.unregister()
                } catch (cleanup: Exception) {
                    ex.addSuppressed(cleanup)
                }
            }
            registrations = emptyList()
            runtime = null
            created.close()
            throw ex
        }
    }

    override suspend fun onEnable() {
        initialize()
    }

    override suspend fun onDisable() {
        registrations.forEach { it.unregister() }
        registrations = emptyList()
        val previous = runtime
        runtime = null
        previous?.close()
    }
}
