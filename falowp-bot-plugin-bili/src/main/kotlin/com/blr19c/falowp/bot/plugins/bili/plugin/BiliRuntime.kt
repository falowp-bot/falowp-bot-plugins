package com.blr19c.falowp.bot.plugins.bili.plugin

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.auth.database.DatabaseBiliSessionStore
import com.blr19c.falowp.bot.plugins.bili.plugin.delivery.BiliDeliveryService
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliRenderer
import com.blr19c.falowp.bot.plugins.bili.plugin.storage.BiliStore
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.SubscriptionService
import com.blr19c.falowp.bot.plugins.bili.plugin.task.BiliPolling
import kotlinx.coroutines.sync.Mutex
import java.io.Closeable

/**
 * 插件资源容器,仅在插件能力启用时创建
 */
internal class BiliRuntime(val config: BiliPluginConfig) : Closeable {
    val store = BiliStore(config.databaseName)
    val client = BiliClient(sessionStore = DatabaseBiliSessionStore(config.sessionId, config.databaseName))
    val renderer = BiliRenderer(config.cardEnabled, client::picture)
    val loginMutex = Mutex()
    val subscriptions = SubscriptionService(client, store)
    val polling = BiliPolling(client, store, config)
    val delivery = BiliDeliveryService(store, renderer, config)

    override fun close() = client.close()
}
