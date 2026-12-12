package com.blr19c.falowp.bot.plugins.bili.plugin.delivery

import com.blr19c.falowp.bot.plugins.bili.plugin.BiliPluginConfig
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliRenderer
import com.blr19c.falowp.bot.plugins.bili.plugin.storage.BiliStore
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.DeliveryType
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.BotMessageContext
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 按接收方投递,成功后删除待投递记录,失败按指数退避重试
 */
internal class BiliDeliveryService(
    private val store: BiliStore, private val renderer: BiliRenderer,
    private val config: BiliPluginConfig
) : Log {
    private val mutex = Mutex()

    suspend fun deliver(owner: BotApi) = mutex.withLock {
        val types = listOfNotNull(
            DeliveryType.DYNAMIC.takeIf { config.dynamicEnabled },
            DeliveryType.LIVE.takeIf { config.liveEnabled }
        )
        for (delivery in store.due(types, config.retentionDays)) {
            (val id, val target, val card) = delivery
            try {
                val bot = AdapterApplication.resolveBot(
                    target.botTarget(), owner.originalClass, BotMessageContext(target.botId, target.sourceType)
                )
                val message = renderer.message(card)
                if (!store.pending(id)) continue
                if (target.sourceType == SourceTypeEnum.GROUP) bot.sendGroup(message, sourceId = target.sourceId)
                else bot.sendPrivate(message, sourceId = target.sourceId)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                store.failed(delivery, config.maxAttempts)
                log().warn(
                    "B站推送失败 UID:{} 次数:{} 类型:{}",
                    delivery.uid,
                    delivery.attempts + 1,
                    ex.javaClass.simpleName
                )
                continue
            }
            store.delivered(id)
        }
    }
}
