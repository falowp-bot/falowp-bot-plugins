package com.blr19c.falowp.bot.plugins.user

import com.blr19c.falowp.bot.plugins.user.service.UserObservation
import com.blr19c.falowp.bot.plugins.user.service.UserRepository
import com.blr19c.falowp.bot.plugins.user.service.UserSynchronizer
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.listener.hooks.ReceiveMessageHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.pluginConfigProperty
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

/**
 * 根据消息发送者同步用户资料及会话活跃时间
 */
@Plugin(
    name = "用户资料",
    tag = "系统",
    desc = "同步消息发送者的资料和会话活跃时间",
    hidden = true,
    helpRegex = """用户资料同步|资料同步"""
)
class UserSync : PluginLifecycle, Log, HelpProvider {
    override val help = help {
        hero("用户资料", "收到消息后自动同步，无需发送指令")
        section("资料同步") {
            item("用户资料", "收到消息时，根据发送者的资料更新昵称和头像。")
            item("会话记录", "按会话记录用户最近一次活跃的时间。")
        }
    }

    @Volatile
    private var synchronizer: UserSynchronizer? = createSynchronizer()
    private val nextErrorLog = AtomicLong()

    private val receive = beforeHook<ReceiveMessageHook> { (val message = receiveMessage) ->
        val current = synchronizer ?: return@beforeHook
        val identity = message.userIdentityOrNull() ?: return@beforeHook
        val conversation = message.userConversationOrNull() ?: return@beforeHook
        if (message.sender.id == message.self.id) return@beforeHook
        val observation = UserObservation(
            identity,
            conversation,
            message.sender.nickname.take(256),
            message.sender.avatar.urlOrNull()?.takeIf(::validAvatarUrl),
            message.sender.auth,
            Instant.now()
        )
        try {
            current.observe(observation)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            val now = System.currentTimeMillis()
            val next = nextErrorLog.get()
            if (now >= next && nextErrorLog.compareAndSet(next, now + 60_000)) {
                log().error("用户资料同步失败，后续消息会重试", ex)
            }
        }
    }

    /**
     * 读取同步间隔和缓存容量，创建同步器
     */
    private fun createSynchronizer(): UserSynchronizer {
        val seconds = pluginConfigProperty("syncIntervalSeconds") { "300" }.toLong()
        val capacity = pluginConfigProperty("syncCacheCapacity") { "10000" }.toInt()
        require(seconds in 1..3600 && capacity in 100..100000) { "用户同步配置超出允许范围" }
        return UserSynchronizer(
            save = UserRepository::observe,
            intervalNanos = seconds * 1_000_000_000,
            capacity = capacity
        )
    }

    /**
     * 丢弃节流缓存，数据库写入始终由消息处理协程等待完成
     */
    override suspend fun onDisable() {
        synchronizer = null
    }

    /**
     * 重新启用时重置同步器，下一条消息立即同步
     */
    override suspend fun onEnable() {
        nextErrorLog.set(0)
        synchronizer = createSynchronizer()
    }

    init {
        receive.register()
    }
}
