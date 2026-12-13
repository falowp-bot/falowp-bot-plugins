package com.blr19c.falowp.bot.plugins.bili.api.client

import java.net.URI

/**
 * B站客户端配置,不读取插件配置或初始化后台任务
 */
class BiliConfig(
    val timeoutMillis: Long = 15_000,
    val retries: Int = 2,
    val maxResponseBytes: Int = 8 * 1024 * 1024,
    val requestIntervalMillis: Long = 300,
    val userAgent: String = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36",
    val apiBase: String = "https://api.bilibili.com",
    val passportBase: String = "https://passport.bilibili.com",
    val liveBase: String = "https://api.live.bilibili.com",
    val webBase: String = "https://www.bilibili.com",
    val suggestBase: String = "https://s.search.bilibili.com",
    val dynamicBase: String = "https://api.vc.bilibili.com",
    val memberBase: String = "https://member.bilibili.com",
    val uploadTimeoutMillis: Long = 300_000,
    val uploadConcurrency: Int = 3,
) {
    init {
        require(uploadConcurrency in 1..8)
        require(uploadTimeoutMillis in 100..3_600_000)
        require(maxResponseBytes in 1024..64 * 1024 * 1024)
        require(timeoutMillis in 100..120_000 && retries in 0..3 && requestIntervalMillis in 0..60_000)
        require(userAgent.isNotBlank() && userAgent.none { it == '\r' || it == '\n' })
        listOf(apiBase, passportBase, liveBase, webBase, suggestBase, dynamicBase, memberBase).forEach {
            val uri = URI(it)
            require(uri.host != null && uri.rawQuery == null && uri.rawFragment == null && uri.userInfo == null)
            require(
                uri.scheme == "https" || uri.scheme == "http" && uri.host in setOf(
                    "localhost",
                    "127.0.0.1",
                    "[::1]"
                )
            )
        }
    }
}
