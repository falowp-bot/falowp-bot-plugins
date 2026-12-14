package com.blr19c.falowp.bot.plugins.browser.runtime

import com.blr19c.falowp.bot.plugins.browser.BrowserConfig
import com.blr19c.falowp.bot.system.Log
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Playwright
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * 在同一线程创建、操作和关闭Playwright实例
 */
internal class BrowserWorker(index: Int, private val config: BrowserConfig) : Log {
    private val dispatcher = Executors.newSingleThreadExecutor(
        Thread.ofPlatform().name("falowp-browser-$index").daemon(true).factory()
    ).asCoroutineDispatcher()
    private var playwright: Playwright? = null
    private var browser: Browser? = null

    /**
     * 每次调用使用独立的上下文，结束时一并关闭其中的页面
     */
    suspend fun <T> execute(options: Browser.NewContextOptions, block: BrowserContext.() -> T): T {
        return withContext(dispatcher) {
            browser().newContext(options).use { context ->
                ensureActive()
                context.setDefaultTimeout(config.timeoutMillis.toDouble())
                block(context)
            }
        }
    }

    /**
     * 浏览器断开后在下次调用时重新启动，避免重复执行有副作用的操作
     */
    private fun browser(): Browser {
        browser?.takeIf { it.isConnected }?.let { return it }
        release()
        val options = BrowserType.LaunchOptions()
            .setHeadless(config.headless)
            .setTimeout(config.timeoutMillis.toDouble())
        val driver = Playwright.CreateOptions()
        config.executablePath?.let {
            options.setExecutablePath(it)
            driver.setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
        }
        val instance = Playwright.create(driver)
        playwright = instance
        try {
            return instance.chromium().launch(options).also { browser = it }
        } catch (ex: Exception) {
            release()
            throw ex
        }
    }

    /**
     * 浏览器异常断开时仍需释放驱动进程
     */
    private fun release() {
        runCatching { browser?.close() }.onFailure { log().warn("关闭浏览器失败", it) }
        runCatching { playwright?.close() }.onFailure { log().warn("关闭Playwright失败", it) }
        browser = null
        playwright = null
    }

    /**
     * 在所属线程释放资源后关闭调度器
     */
    suspend fun close() {
        dispatcher.use { withContext(it) { release() } }
    }
}
