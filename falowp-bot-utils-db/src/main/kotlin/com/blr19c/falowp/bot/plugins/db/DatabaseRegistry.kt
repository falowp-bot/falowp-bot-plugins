package com.blr19c.falowp.bot.plugins.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * 数据源注册表，拥有连接池并跟踪通过插件入口执行的事务
 */
internal class DatabaseRegistry(configs: List<DatabaseConfig>) {
    private val lock = Any()
    private val closeMutex = Mutex()
    private val pools = linkedMapOf<String, HikariDataSource>()
    private val databases = linkedMapOf<String, Database>()
    private val drained = CompletableDeferred<Unit>()
    private var accepting = true
    private var closed = false
    private var activeTransactions = 0
    val primaryName: String = configs.singleOrNull { it.primary }?.name ?: configs.single().name

    init {
        try {
            configs.forEach { config ->
                val hikari = HikariConfig().apply {
                    poolName = "falowp-db-${config.name}"
                    configureUrl(config.url)
                    driverClassName = config.driver
                    username = config.username
                    password = config.password
                    maximumPoolSize = config.maximumPoolSize
                    minimumIdle = config.minimumIdle
                    connectionTimeout = config.connectionTimeout
                    validationTimeout = config.validationTimeout
                    idleTimeout = config.idleTimeout
                    maxLifetime = config.maxLifetime
                }
                val pool = DatabasePool(hikari)
                pools[config.name] = pool
                databases[config.name] = Database.connect(pool)
            }
        } catch (ex: Exception) {
            releaseResources()?.let(ex::addSuppressed)
            throw ex
        }
    }

    /**
     * 获取数据源，指定名称不存在时直接报错
     */
    fun database(name: String? = null): Database {
        return synchronized(lock) {
            check(accepting) { "数据库插件已停用或正在停用" }
            databases[name ?: primaryName] ?: throw IllegalArgumentException("数据源不存在:$name")
        }
    }

    /**
     * 获取数据源快照，修改快照不会影响内部注册表
     */
    fun snapshot(): Map<String, Database> {
        return synchronized(lock) {
            check(accepting) { "数据库插件已停用或正在停用" }
            databases.toMap()
        }
    }

    /**
     * 执行同步事务，保留原有Transaction接收者
     */
    fun <T> transaction(name: String?, statement: Transaction.() -> T): T {
        val db = acquire(name)
        return try {
            transaction(db) { statement() }
        } finally {
            release()
        }
    }

    /**
     * 执行协程事务，将阻塞JDBC操作放到IO调度器并使用Exposed事务上下文
     */
    suspend fun <T> suspendTransaction(name: String?, statement: suspend JdbcTransaction.() -> T): T {
        val db = acquire(name)
        return try {
            withContext(Dispatchers.IO) {
                suspendTransaction(db = db, statement = statement)
            }
        } finally {
            release()
        }
    }

    /**
     * 获取事务使用权
     */
    private fun acquire(name: String?): Database {
        return synchronized(lock) {
            val db = database(name)
            activeTransactions++
            db
        }
    }

    /**
     * 释放事务使用权
     */
    private fun release() {
        synchronized(lock) {
            activeTransactions--
            if (!accepting && activeTransactions == 0) drained.complete(Unit)
        }
    }

    /**
     * 停止接收事务，等待已有事务结束后关闭连接池
     */
    suspend fun close() {
        closeMutex.withLock {
            if (closed) return
            synchronized(lock) {
                accepting = false
                if (activeTransactions == 0) drained.complete(Unit)
            }
            drained.await()
            val failure = withContext(Dispatchers.IO) { releaseResources() }
            closed = true
            failure?.let { throw it }
        }
    }

    /**
     * 释放全部资源，单个资源失败时仍继续关闭其他数据源
     */
    private fun releaseResources(): Exception? {
        var failure: Exception? = null
        fun attempt(action: () -> Unit) {
            try {
                action()
            } catch (ex: Exception) {
                if (failure == null) failure = ex else failure.addSuppressed(ex)
            }
        }
        databases.values.forEach { db -> attempt { TransactionManager.closeAndUnregister(db) } }
        pools.values.forEach { pool -> attempt { pool.close() } }
        return failure
    }
}
