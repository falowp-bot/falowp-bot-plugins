package com.blr19c.falowp.bot.plugins.bili.plugin.task

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.*
import com.blr19c.falowp.bot.plugins.bili.api.live.BiliRoomInfo
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliPluginConfig
import com.blr19c.falowp.bot.plugins.bili.plugin.event.*
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCards
import com.blr19c.falowp.bot.plugins.bili.plugin.storage.BiliStore
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.*
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.BotApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 动态按UP分页检查,直播批量查询,网络请求不占用数据库事务
 */
internal class BiliPolling(
    private val client: BiliClient,
    private val store: BiliStore,
    private val config: BiliPluginConfig
) : Log {
    private val mutex = Mutex()

    suspend fun poll(bot: BotApi) = mutex.withLock {
        if (config.liveEnabled) {
            val subscribers = store.authors().filter { author -> author.subscriptions.any { it.live } }
            for (batch in subscribers.chunked(50)) {
                val rooms = try {
                    client.live.rooms(batch.map { it.uid }).associateBy { it.uid }
                } catch (ex: CancellationException) {
                    throw ex
                } catch (ex: Exception) {
                    log().warn("B站直播状态查询失败:{}", ex.javaClass.simpleName)
                    continue
                }
                for (author in batch) {
                    val room = rooms[author.uid] ?: continue
                    inspect(author.uid) { live(author, room, bot) }
                }
            }
        }
        if (config.dynamicEnabled) {
            for (author in store.authors()) {
                if (author.subscriptions.none { it.dynamic }) continue
                inspect(author.uid) { dynamic(author, bot) }
            }
        }
    }

    private suspend fun inspect(uid: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("B站订阅检查失败 UID:{} 类型:{}", uid, ex.javaClass.simpleName)
        }
    }

    /**
     * 置顶动态不作为翻页终点,完整读取后再提交进度
     */
    private suspend fun latest(author: AuthorState): List<BiliDynamic> {
        val fresh = mutableListOf<BiliDynamic>()
        var offset = ""
        repeat(config.maxPages) {
            val [items, next, more] = client.dynamic.page(DynamicPageRequest(author.uid, offset))
            items.filterTo(fresh) { (val id, val publishedAt) ->
                id !in author.seen && publishedAt >= author.dynamicSince
            }
            val reachedBaseline = items.any { (val id, val publishedAt, val pinned) ->
                !pinned && (id in author.seen || publishedAt in 1 until author.dynamicSince)
            }
            if (!more || reachedBaseline) {
                return fresh.distinctBy { it.id }.sortedBy { it.publishedAt }
            }
            check(next.isNotBlank() && next != offset) { "B站动态分页游标无效" }
            offset = next
        }
        error("动态积压超过maxPages,需增加分页上限")
    }

    private suspend fun dynamic(author: AuthorState, bot: BotApi) {
        val items = latest(author)
        if (items.isEmpty()) return
        val notify = items.filterNot { it.type.startsWith("DYNAMIC_TYPE_LIVE") }
        val deliveries = notify.flatMap { item ->
            val card = BiliCards.dynamic(item)
            author.subscriptions.mapNotNull { (val target, val dynamic, val dynamicSince) ->
                if (!dynamic || dynamicSince > item.publishedAt) return@mapNotNull null
                BiliDelivery(author.uid, target, DeliveryType.DYNAMIC, card)
            }
        }
        val next = author.copy(
            seen = (author.seen + items.map { it.id }).takeLast(1000),
            dynamicSince = items.maxOf { it.publishedAt }
        )
        if (!store.record(author, next, deliveries, config.maxPending)) return
        for ((val id, val type) in notify) {
            bot.publishEvent(BiliDynamicEvent(author.uid, author.name, id, type))
        }
    }

    private suspend fun live(author: AuthorState, room: BiliRoomInfo, bot: BotApi) {
        if (room.liveStatus == author.liveStatus) return
        val started = room.liveStatus == 1
        val changed = author.liveStatus != null && (started || author.liveStatus == 1)
        val next = author.copy(name = room.name, liveStatus = room.liveStatus)
        val deliveries = if (!changed) emptyList() else author.subscriptions.filter { it.live }.map {
            BiliDelivery(author.uid, it.target, DeliveryType.LIVE, BiliCards.live(room, started))
        }
        if (store.record(author, next, deliveries, config.maxPending) && changed) {
            if (started) bot.publishEvent(BiliLiveStartEvent(room)) else bot.publishEvent(BiliLiveEndEvent(room))
        }
    }
}
