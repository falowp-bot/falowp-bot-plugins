package com.blr19c.falowp.bot.plugins.browser

import com.blr19c.falowp.bot.system.pluginConfigProperty
import java.nio.file.Path

/**
 * 浏览器配置
 */
internal class BrowserConfig {
    enum class Initialization { ASYNC, EAGER, LAZY }

    val initialization = Initialization.valueOf(pluginConfigProperty("initialization").trim().uppercase())
    val executablePath = pluginConfigProperty("executablePath") { "" }
        .trim().takeIf { it.isNotEmpty() }?.let(Path::of)
    val headless = pluginConfigProperty("headless").toBooleanStrict()
    val maxConcurrency = pluginConfigProperty("maxConcurrency").toInt()
    val timeoutMillis = pluginConfigProperty("timeoutMillis").toInt()

    init {
        require(maxConcurrency in 1..8) { "浏览器最大并发任务数必须在1到8之间" }
        require(timeoutMillis > 0) { "浏览器超时时间必须大于0" }
    }
}
