package com.blr19c.falowp.bot.adapter.qqnative.ui.system

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.core.transport.qqDataDirectory
import com.blr19c.falowp.bot.system.adapter.AdapterRuntime
import com.blr19c.falowp.bot.system.adapter.BotAdapter
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginManagement
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.scheduling.Scheduling
import com.blr19c.falowp.bot.system.scheduling.SchedulingTaskInfo
import com.blr19c.falowp.bot.system.scheduling.cron.ApplicationInitTrigger
import com.blr19c.falowp.bot.system.scheduling.tasks.GreetingTask
import com.blr19c.falowp.bot.system.systemVersion
import com.blr19c.falowp.bot.system.systemZoneOffset
import com.sun.management.OperatingSystemMXBean
import com.sun.management.UnixOperatingSystemMXBean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.management.ManagementFactory
import java.time.ZoneId

/**
 * 只采集服务进程可见的资源，不返回启动参数、环境变量、磁盘路径或异常原文
 */
internal suspend fun systemSnapshot(): Map<String, Any?> = withContext(Dispatchers.IO) {
    val runtime = ManagementFactory.getRuntimeMXBean()
    val memory = ManagementFactory.getMemoryMXBean()
    val heap = memory.heapMemoryUsage
    val threads = ManagementFactory.getThreadMXBean()
    val os = ManagementFactory.getOperatingSystemMXBean()
    val system = os as? OperatingSystemMXBean
    val unix = os as? UnixOperatingSystemMXBean
    val disk = qqDataDirectory().toFile()
    val diskTotal = disk.totalSpace.takeIf { it > 0 }
    val tasks = Scheduling.taskInfos()
    mapOf(
        "systemVersion" to systemVersion(),
        "uptime" to runtime.uptime, "started" to runtime.startTime, "zone" to ZoneId.systemDefault().id,
        "java" to Runtime.version().toString(), "vm" to runtime.vmName, "vendor" to runtime.vmVendor,
        "os" to os.name, "osVersion" to os.version, "arch" to os.arch, "processors" to os.availableProcessors,
        "cpu" to system?.processCpuLoad?.takeIf { it >= 0 },
        "systemCpu" to system?.cpuLoad?.takeIf { it >= 0 },
        "cpuTime" to system?.processCpuTime?.takeIf { it >= 0 }?.div(1_000_000),
        "memoryTotal" to system?.totalMemorySize?.takeIf { it > 0 },
        "memoryFree" to system?.freeMemorySize?.takeIf { it >= 0 },
        "diskTotal" to diskTotal, "diskAvailable" to diskTotal?.let { disk.usableSpace },
        "openFiles" to unix?.openFileDescriptorCount, "fileLimit" to unix?.maxFileDescriptorCount,
        "threads" to threads.threadCount, "peakThreads" to threads.peakThreadCount,
        "daemonThreads" to threads.daemonThreadCount, "classes" to ManagementFactory.getClassLoadingMXBean().loadedClassCount,
        "used" to heap.used, "committed" to heap.committed, "max" to heap.max.takeIf { it > 0 },
        "nonHeap" to memory.nonHeapMemoryUsage.used,
        "collectors" to ManagementFactory.getGarbageCollectorMXBeans().map { collector ->
            mapOf(
                "name" to collector.name,
                "count" to collector.collectionCount.takeIf { it >= 0 },
                "millis" to collector.collectionTime.takeIf { it >= 0 }
            )
        },
        "components" to registeredComponents(tasks),
        "scheduleOffset" to systemZoneOffset().id.replace("Z", "+00:00"),
        "schedules" to tasks.map { (val id, val originalClass, val trigger) ->
            val name = when {
                originalClass != GreetingTask::class.qualifiedName -> originalClass.substringAfterLast('.')
                id == GreetingTask.goodMorning.pluginId -> "系统早安事件"
                id == GreetingTask.goodNight.pluginId -> "系统晚安事件"
                else -> "系统问候事件"
            }
            mapOf("id" to id, "name" to name, "owner" to originalClass, "trigger" to triggerInfo(trigger))
        }
    )
}

private fun registeredComponents(tasks: List<SchedulingTaskInfo>): List<Map<String, Any?>> {
    val handlers = PluginManagement.messagePluginInfos().groupBy { it.originalClass.java }
    val scheduleCounts = tasks.groupingBy { it.originalClass }.eachCount()
    val adapters = AdapterRuntime.infos()
    return adapters.map { (val id, val state, val version) ->
        val name = if (id == QQNativeApplication::class.java.name) "QQ Native"
        else registeredClass(id)?.getAnnotation(BotAdapter::class.java)?.name ?: id.substringAfterLast('.')
        mapOf("kind" to "adapter", "id" to id, "name" to name, "state" to state, "version" to version)
    } + PluginRuntime.infos().mapNotNull { (val id, val name, val state, val tag, val running, val version) ->
        //路由、能力和定时任务也会注册运行条目，只有显式声明的插件和工具才属于组件列表
        if (adapters.any { it.id == id }) return@mapNotNull null
        val type = registeredClass(id) ?: return@mapNotNull null
        val kind = when {
            type.isAnnotationPresent(Plugin::class.java) -> "plugin"
            type.isAnnotationPresent(PluginUtils::class.java) -> "utility"
            else -> return@mapNotNull null
        }
        val entries = handlers[type].orEmpty()
        mapOf(
            "kind" to kind, "id" to id, "name" to name, "state" to state,
            "tag" to tag, "running" to running, "version" to version,
            "handlers" to entries.size, "enabledHandlers" to entries.count { it.pluginEnable },
            "schedules" to (scheduleCounts[type.kotlin.qualifiedName] ?: 0)
        )
    }
}

/**
 * 只读取已注册类型的注解，不触发类初始化
 */
private fun registeredClass(id: String): Class<*>? = try {
    Class.forName(id, false, Thread.currentThread().contextClassLoader)
} catch (_: ClassNotFoundException) {
    null
} catch (_: LinkageError) {
    null
}

private val cronPattern = Regex("""CronTrigger\(cron=([\w*,?#/ -]+), useGreeting=(true|false)\)""")
private val periodicPattern = Regex(
    """PeriodicTrigger\(fixedRate=(true|false), period=([\d. dhmsuµn]+), initialDelay=([\d. dhmsuµn]+), useGreeting=(true|false)\)"""
)

/**
 * 调度器只提供触发器的字符串描述，避免直接暴露自定义触发器的内部字段
 */
private fun triggerInfo(trigger: String): Map<String, Any> {
    cronPattern.matchEntire(trigger)?.let {
        val [cron, greeting] = it.destructured
        return mapOf("kind" to "cron", "cron" to cron, "greeting" to greeting.toBoolean())
    }
    periodicPattern.matchEntire(trigger)?.let {
        val [fixedRate, period, delay, greeting] = it.destructured
        return mapOf(
            "kind" to "periodic", "fixedRate" to fixedRate.toBoolean(), "period" to period,
            "delay" to delay, "greeting" to greeting.toBoolean()
        )
    }
    val init = trigger.startsWith(ApplicationInitTrigger::class.java.name + "@")
    return mapOf("kind" to if (init) "init" else "custom")
}
