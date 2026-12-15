@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.s3

import com.blr19c.falowp.bot.plugins.s3.capability.S3Capabilities
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.resource.MediaStorage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 对象存储管理器
 */
@PluginUtils
internal object S3 : S3Capabilities(), PluginLifecycle, Log {

    private val lock = Any()
    private val lifecycle = Mutex()
    private var client: S3Client? = null
    private var registration: AutoCloseable? = null

    init {
        runBlocking { configure() }
    }

    /**
     * 初始化对象存储
     */
    private suspend fun configure() {
        lifecycle.withLock {
            synchronized(lock) { check(client == null) { "对象存储已经初始化" } }
            log().info("初始化S3")
            val config = S3Config.load()
            val newClient = S3Client(config)
            try {
                config.temporaryRetentionDays?.let { days ->
                    newClient.configureTemporaryCleanup(days)
                }
                currentCoroutineContext().ensureActive()
                synchronized(lock) {
                    if (config.registerMediaStorage) {
                        registration = MediaStorage.register(newClient::uploadTemporaryResource)
                    }
                    client = newClient
                }
            } catch (ex: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    try {
                        newClient.close()
                    } catch (closeFailure: Exception) {
                        ex.addSuppressed(closeFailure)
                    }
                }
                throw ex
            }
            log().info("初始化S3完成")
        }
    }

    /**
     * 获取共享客户端
     */
    internal fun client(): S3Client {
        return synchronized(lock) {
            client ?: throw IllegalStateException("对象存储未启用")
        }
    }

    /**
     * 重新启用对象存储
     */
    override suspend fun onEnable() {
        configure()
    }

    /**
     * 停用对象存储并释放资源
     */
    override suspend fun onDisable() {
        lifecycle.withLock {
            val previous = synchronized(lock) {
                registration?.close()
                registration = null
                client.also { client = null }
            }
            withContext(NonCancellable + Dispatchers.IO) { previous?.close() }
        }
    }
}

/**
 * 获取共享对象存储客户端，由插件管理生命周期，调用方不应关闭
 */
fun s3Client(): S3Storage {
    return S3.client()
}
