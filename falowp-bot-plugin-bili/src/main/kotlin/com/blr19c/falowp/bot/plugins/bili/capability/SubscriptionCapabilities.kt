package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliPlugin
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliRuntime
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.target
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext

/**
 * 订阅按已校验的会话隔离,能力输入不允许指定任意推送目标
 */
internal fun BiliCapabilities.subscriptions(runtime: BiliRuntime) {
    val subscriptions = SubscriptionOperations(runtime)
    read("subscription.list", "当前会话的订阅列表", subscriptions::list)
    manage("subscription.remove", "取消订阅", subscriptions::remove)
    if (runtime.config.subscriptionsEnabled) {
        manage("subscription.add", "添加或修改订阅", subscriptions::add)
        manage("subscription.retry", "重试失败推送", subscriptions::retry)
    }
}

internal data class SubscriptionInfo(val uid: String, val name: String, val dynamic: Boolean, val live: Boolean)

internal class SubscriptionOperations(private val runtime: BiliRuntime) {
    private suspend fun CapabilityContext.destination() = resolveConversationBotApi(BiliPlugin::class).target()

    suspend fun list(context: CapabilityContext): List<SubscriptionInfo> {
        val selected = context.destination()
        return runtime.store.authors().mapNotNull { (val uid, val name, val subscriptions) ->
            (val dynamic, val live) = subscriptions.singleOrNull { it.target == selected } ?: return@mapNotNull null
            SubscriptionInfo(uid, name, dynamic, live)
        }
    }

    suspend fun add(context: CapabilityContext, uid: String, dynamic: Boolean = true, live: Boolean = true): SubscriptionInfo {
        requireId(uid)
        val includeDynamic = dynamic && runtime.config.dynamicEnabled
        val includeLive = live && runtime.config.liveEnabled
        require(includeDynamic || includeLive) { "当前未开启此类推送" }
        val name = runtime.subscriptions.add(uid, context.destination(), includeDynamic, includeLive)
        return SubscriptionInfo(uid, name, includeDynamic, includeLive)
    }

    suspend fun remove(context: CapabilityContext, uid: String): Boolean {
        requireId(uid)
        return runtime.subscriptions.remove(uid, context.destination())
    }

    suspend fun retry(context: CapabilityContext) = runtime.store.retry(context.destination())
}
