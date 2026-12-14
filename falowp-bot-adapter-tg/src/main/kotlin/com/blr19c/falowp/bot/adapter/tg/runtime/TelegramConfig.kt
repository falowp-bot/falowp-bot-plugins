package com.blr19c.falowp.bot.adapter.tg.runtime

import com.blr19c.falowp.bot.adapter.tg.api.TelegramUpdate
import com.blr19c.falowp.bot.system.adapterConfigListProperty
import com.blr19c.falowp.bot.system.adapterConfigProperty
import com.blr19c.falowp.bot.system.systemConfigProperty

/**
 * 每次启动适配器时读取配置，令牌不放入可打印的数据类
 */
internal class TelegramConfig {
    val token = adapterConfigProperty("tg.token").trim()
    val proxy = adapterConfigProperty("tg.proxyUrl") { "" }.trim()
    val database = adapterConfigProperty("tg.databaseName") { "" }.trim().ifEmpty { null }
    val pollingSeconds = adapterConfigProperty("tg.pollingSeconds") { "30" }.toInt()
    val updates = adapterConfigListProperty("tg.allowedUpdates") { emptyList() }
        .ifEmpty { TelegramUpdate.types }.plus("my_chat_member").distinct()
    val retentionMinutes = adapterConfigProperty("tg.mediaRetentionMinutes") { "60" }.toInt()
    val nickname = if (adapterConfigProperty("tg.syncNickname") { "false" }.toBooleanStrict()) {
        systemConfigProperty("nickname").trim().also { require(it.length in 1..64) { "Telegram 机器人名称长度无效" } }
    } else null

    init {
        require(updates.all { it in TelegramUpdate.types }) { "TG 订阅列表包含未知更新类型" }
        require(pollingSeconds in 1..50) { "TG 长轮询时间必须在 1 到 50 秒之间" }
        require(retentionMinutes in 1..1440) { "TG 媒体保留时间必须在 1 到 1440 分钟之间" }
    }
}
