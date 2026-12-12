package com.blr19c.falowp.bot.plugins.bili.plugin.task

import com.blr19c.falowp.bot.plugins.bili.plugin.BiliRuntime
import com.blr19c.falowp.bot.system.plugin.PluginRegister
import com.blr19c.falowp.bot.system.plugin.task.periodicScheduling
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 采集、投递和会话维护分开调度
 */
internal fun biliTasks(service: BiliRuntime): List<PluginRegister> = buildList {
    val config = service.config
    if (config.dynamicEnabled || config.liveEnabled) {
        add(periodicScheduling(config.pollSeconds.seconds, initialDelay = 10.seconds) {
            service.polling.poll(this)
        })
        add(periodicScheduling(config.deliverySeconds.seconds, initialDelay = 15.seconds) {
            service.delivery.deliver(this)
        })
    }
    add(periodicScheduling(6.hours, initialDelay = 1.minutes, useGreeting = false) {
        if (!service.loginMutex.tryLock()) return@periodicScheduling
        try {
            if (service.client.auth.status().loggedIn) service.client.auth.refreshIfNeeded()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("B站会话维护失败:{}", ex.javaClass.simpleName)
        } finally {
            service.loginMutex.unlock()
        }
    })
}
