@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.db

import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.pluginConfigList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.Database as ExposedDatabase

/**
 * 数据源管理器
 */
@PluginUtils
object Database : PluginLifecycle, Log {

    private val lock = Any()
    private var registry: DatabaseRegistry? = null

    init {
        configure()
    }

    /**
     * 初始化数据源，配置和连接池全部成功后才发布注册表
     */
    private fun configure() {
        synchronized(lock) {
            check(registry == null) { "数据库插件已经初始化" }
            log().info("初始化Database")
            val configs = DatabaseConfig.parse(pluginConfigList("").map { it.toMap() })
            val initialized = DatabaseRegistry(configs)
            registry = initialized
            log().info("已加载的数据源:${configs.map { it.name }},主要数据源:${initialized.primaryName}")
            log().info("初始化Database完成")
        }
    }

    /**
     * 获取当前注册表
     */
    internal fun registry(): DatabaseRegistry {
        return synchronized(lock) {
            registry ?: throw IllegalStateException("数据库插件未启用")
        }
    }

    /**
     * 重新启用时读取配置并创建连接池
     */
    override suspend fun onEnable() {
        withContext(Dispatchers.IO) { configure() }
    }

    /**
     * 停用时等待插件事务结束并释放连接池
     */
    override suspend fun onDisable() {
        val previous = synchronized(lock) { registry } ?: return
        previous.close()
        synchronized(lock) { registry = null }
    }
}

/**
 * 在指定数据源执行同步事务，未指定名称时使用主数据源
 */
fun <T> multiTransaction(name: String? = null, statement: Transaction.() -> T): T {
    return Database.registry().transaction(name, statement)
}

/**
 * 在IO调度器执行协程事务，挂起后继续使用同一事务上下文
 */
suspend fun <T> suspendMultiTransaction(name: String? = null, statement: suspend JdbcTransaction.() -> T): T {
    return Database.registry().suspendTransaction(name, statement)
}

/**
 * 获取指定数据源，不存在时直接报错
 */
fun database(name: String): ExposedDatabase {
    return Database.registry().database(name)
}

/**
 * 获取主数据源
 */
fun primaryDatabase(): ExposedDatabase {
    return Database.registry().database()
}

/**
 * 获取数据源快照；直接使用Exposed事务时由调用方协调插件停用
 */
fun databaseMap(): Map<String, ExposedDatabase> {
    return Database.registry().snapshot()
}
