package com.blr19c.falowp.bot.plugins.bili.plugin.subscription

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicPageRequest
import com.blr19c.falowp.bot.plugins.bili.plugin.storage.BiliStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 订阅业务,新UP只建立当前状态基线,不推送历史内容
 */
internal class SubscriptionService(private val client: BiliClient, private val store: BiliStore) {
    private val mutex = Mutex()

    /**
     * 首次开启某一类订阅时建立基线,更新其他类型不重置已有进度
     */
    suspend fun add(uid: String, target: SubscriptionTarget, dynamic: Boolean, live: Boolean): String = mutex.withLock {
        require(dynamic || live)
        val previous = store.author(uid)
        val author = previous ?: AuthorState(uid, client.user.profile(uid).name)
        val subscriptions = author.subscriptions
        val old = subscriptions.find { it.target == target }
        if (old != null && old.dynamic == dynamic && old.live == live) return@withLock author.name
        val now = System.currentTimeMillis() / 1000
        val since = if (dynamic && old?.dynamic == true) old.dynamicSince else now
        val updated = subscriptions.filterNot { it.target == target } + BiliSubscription(target, dynamic, live, since)
        val page =
            if (dynamic && subscriptions.none { it.dynamic }) client.dynamic.page(DynamicPageRequest(uid)) else null
        val status = if (live && subscriptions.none { it.live }) {
            // 尚未开通直播间时按未开播建立基线，后续首次开播也要推送
            client.live.rooms(listOf(uid)).find { it.uid == uid }?.liveStatus ?: 0
        } else author.liveStatus
        val next = author.copy(
            subscriptions = updated,
            seen = page?.items?.map { it.id } ?: author.seen,
            dynamicSince = if (page != null) now else author.dynamicSince,
            liveStatus = status
        )
        store.subscribe(previous, next, target)
        author.name
    }

    suspend fun remove(uid: String, target: SubscriptionTarget): Boolean = mutex.withLock {
        val author = store.author(uid) ?: return@withLock false
        val remaining = author.subscriptions.filterNot { it.target == target }
        if (remaining.size == author.subscriptions.size) return@withLock false
        store.subscribe(author, author.copy(subscriptions = remaining), target)
        true
    }
}
