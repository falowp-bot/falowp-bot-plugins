package com.blr19c.falowp.bot.plugins.bili.plugin.subscription

import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCard
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import java.util.UUID

/**
 * 从当前会话定位唯一机器人账号,不猜测跨适配器目标
 */
internal fun BotApi.target(): SubscriptionTarget {
    (val source, val self, val adapter) = receiveMessage
    val candidates = AdapterApplication.botInfos().filter {
        it["botId"] == self.id && adapter.id in setOf(it["adapterId"], it["messageAdapterId"])
    }
    require(candidates.size == 1) { "无法确定机器人账号" }
    return SubscriptionTarget(
        candidates.single().getValue("adapterId"),
        self.id,
        source.id,
        source.type
    )
}

/**
 * 订阅目标,同时区分适配器、账号、会话类型和会话ID
 */
internal data class SubscriptionTarget(
    val adapterId: String,
    val botId: String,
    val sourceId: String,
    val sourceType: SourceTypeEnum
) {
    init {
        require(adapterId.isNotBlank() && botId.isNotBlank() && sourceId.isNotBlank())
        require(sourceType == SourceTypeEnum.GROUP || sourceType == SourceTypeEnum.PRIVATE)
    }

    fun botTarget(): BotTarget = BotTarget(adapterId, botId, sourceId)
}

/**
 * 单个接收方的订阅选项
 */
internal data class BiliSubscription(
    val target: SubscriptionTarget,
    val dynamic: Boolean,
    val live: Boolean,
    val dynamicSince: Long = System.currentTimeMillis() / 1000
) {
    fun accepts(type: DeliveryType): Boolean = when (type) {
        DeliveryType.DYNAMIC -> dynamic
        DeliveryType.LIVE -> live
    }
}

/**
 * 每个UP的订阅及检查进度
 */
internal data class AuthorState(
    val uid: String,
    val name: String,
    val subscriptions: List<BiliSubscription> = emptyList(),
    val seen: List<String> = emptyList(),
    val dynamicSince: Long = 0,
    val liveStatus: Int? = null
)

/**
 * 投递类型
 */
internal enum class DeliveryType {
    DYNAMIC, LIVE
}

/**
 * 每个接收方独立投递
 */
internal data class BiliDelivery(
    val uid: String,
    val target: SubscriptionTarget,
    val type: DeliveryType,
    val card: BiliCard,
    val id: String = UUID.randomUUID().toString(),
    val attempts: Int = 0,
    val nextAttempt: Long = 0,
    val failed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
