package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.plugins.ai.access.AiExecutions
import com.blr19c.falowp.bot.plugins.ai.access.AiInvocations
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.resource.AiResourceCache
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.plugin.task.TaskPluginRegister
import com.blr19c.falowp.bot.system.scheduling.cron.PeriodicTrigger
import kotlin.time.Duration.Companion.seconds

/**
 * AI共用资源的生命周期,清理任务交给系统调度
 */
@PluginUtils
internal object AiRuntime : PluginLifecycle {
    private val registered by lazy {
        TaskPluginRegister(PeriodicTrigger(false, 1.seconds, 1.seconds, false), {
            AiResourceCache.cleanUp()
            AiMessageMode.cleanUp()
            AiInvocations.cleanUp()
            AiExecutions.cleanUp()
        }, AiRuntime::class).register()
    }

    init {
        configure()
    }

    fun configure() {
        check(PluginRuntime.enabled(AiRuntime::class)) { "AI共用资源已停用" }
        registered
    }

    override suspend fun onDisable() {
        AiResourceCache.clear()
        AiExecutions.cancelAll()
        AiInvocations.clear()
        AiMessageMode.clear()
    }
}
