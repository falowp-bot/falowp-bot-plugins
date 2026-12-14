package com.blr19c.falowp.bot.plugins.browser.runtime

import com.blr19c.falowp.bot.plugins.browser.BrowserConfig
import com.blr19c.falowp.bot.plugins.browser.BrowserConfig.Initialization
import com.blr19c.falowp.bot.system.Log
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * 浏览器实例池
 * 优先复用刚归还的实例，串行调用只启动一个浏览器
 */
internal class BrowserPool private constructor(config: BrowserConfig) : Log {
    private val workers = List(config.maxConcurrency) { BrowserWorker(it, config) }
    private val available = ConcurrentLinkedDeque(workers)
    private val permits = Semaphore(workers.size)
    private var startup: Job? = null

    /**
     * 后台预热期间到达的任务等待同一次初始化
     */
    suspend fun <T> execute(options: Browser.NewContextOptions, block: BrowserContext.() -> T): T {
        startup?.join()
        return useWorker(options, block)
    }

    private suspend fun <T> useWorker(options: Browser.NewContextOptions, block: BrowserContext.() -> T): T {
        return permits.withPermit {
            val worker = available.removeFirst()
            try {
                worker.execute(options, block)
            } finally {
                available.addFirst(worker)
            }
        }
    }

    /**
     * 启动阶段只预热一个实例，其余实例随实际并发量启动
     */
    private suspend fun warmUp() {
        useWorker(Browser.NewContextOptions()) { newPage() }
    }

    /**
     * 插件停止接收任务且所有调用结束后释放浏览器
     */
    suspend fun close() = withContext(NonCancellable) {
        startup?.cancelAndJoin()
        workers.forEach { it.close() }
    }

    private fun startAsync(): Job = CoroutineScope(Dispatchers.Default).launch {
        try {
            warmUp()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("浏览器预热失败，下次调用时重新启动", ex)
        }
    }

    companion object {
        /**
         * 同步预热失败时回收已创建的线程和进程
         */
        suspend fun create(config: BrowserConfig): BrowserPool {
            val pool = BrowserPool(config)
            try {
                when (config.initialization) {
                    Initialization.LAZY -> Unit
                    Initialization.EAGER -> pool.warmUp()
                    Initialization.ASYNC -> pool.startup = pool.startAsync()
                }
                return pool
            } catch (ex: Throwable) {
                pool.close()
                throw ex
            }
        }
    }
}
