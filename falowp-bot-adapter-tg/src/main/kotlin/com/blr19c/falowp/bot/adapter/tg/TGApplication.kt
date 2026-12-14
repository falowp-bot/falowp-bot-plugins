package com.blr19c.falowp.bot.adapter.tg

import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.adapter.tg.database.TelegramStore
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramConfig
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.adapter.BotAdapter
import com.blr19c.falowp.bot.system.adapter.BotAdapterLifecycle
import com.blr19c.falowp.bot.system.adapter.BotAdapterRegister
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Telegram 官方机器人适配器
 */
@BotAdapter(name = "TG")
class TGApplication : BotAdapterLifecycle {
    private var session: TelegramSession? = null

    override suspend fun start(register: BotAdapterRegister) {
        val config = TelegramConfig()
        start(register, config, TelegramClient(config.token, config.proxy))
    }

    internal suspend fun start(register: BotAdapterRegister, config: TelegramConfig, client: TelegramClient) {
        var created: TelegramSession? = null
        try {
            check(active.get() == null) { "Telegram 适配器已启动" }
            val me = client.getMe()
            check(me.bot && me.id > 0) { "Telegram 机器人身份无效" }
            val webhook = client.call("getWebhookInfo")
            check(webhook.path("url").asString("").isEmpty()) { "此机器人已配置 Webhook，无法启动长轮询" }
            val store = TelegramStore(me.id, config.database)
            val cursor = store.initialize()
            val name = config.nickname?.takeIf { it != me.displayName }
            if (name != null) client.call("setMyName", mapOf("name" to name))
            val user = if (name == null) me else me.copy(firstName = name, lastName = null)
            created = TelegramSession(client, store, user, config)
            check(active.compareAndSet(null, created)) { "Telegram 适配器已启动" }
            session = created
            AdapterApplication.botApiSupportRegister(created.support)
            created.capabilities.register()
            register.finish(this)
            created.start(cursor)
        } catch (ex: Throwable) {
            if (created == null) client.close() else release(created)
            throw ex
        }
    }

    override suspend fun stop() {
        session?.let { release(it) }
    }

    private suspend fun release(current: TelegramSession) = withContext(NonCancellable) {
        active.compareAndSet(current, null)
        if (session === current) session = null
        AdapterApplication.botApiSupportUnregister(current.support)
        try {
            current.capabilities.unregister()
        } finally {
            current.stop()
        }
    }

    internal companion object {
        private val active = AtomicReference<TelegramSession>()

        fun session(botId: String): TelegramSession {
            return checkNotNull(active.get()?.takeIf { it.botId == botId }) { "Telegram 机器人已停止或账号已切换" }
        }
    }
}
