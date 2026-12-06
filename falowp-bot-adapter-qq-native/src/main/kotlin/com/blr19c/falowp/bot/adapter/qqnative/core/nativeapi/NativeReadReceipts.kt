package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.slf4j.LoggerFactory
import tools.jackson.databind.JsonNode
import kotlin.time.Duration.Companion.milliseconds

/**
 * 合并同一会话的已读回执，独立处理失败与重试
 */
internal class NativeReadReceipts(private val bridge: NativeBridge, scope: CoroutineScope) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val pending = linkedSetOf<Peer>()
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val processing = scope.launch(start = CoroutineStart.LAZY) {
        while (signal.receiveCatching().isSuccess) {
            delay(250.milliseconds)
            val peers = synchronized(pending) { pending.toList().also { pending.clear() } }
            peers.forEach { mark(it) }
        }
    }

    fun start() {
        processing.start()
    }

    fun receive(rows: List<JsonNode>) {
        val peers = rows.filter { it.i("chatType") in listOf(1, 2) && it.s("peerUid").isNotBlank() }
            .map { Peer(it.i("chatType"), it.s("peerUid")) }
        if (peers.isEmpty()) return
        synchronized(pending) { pending.addAll(peers) }
        signal.trySend(Unit)
    }

    private suspend fun mark(peer: Peer) {
        repeat(3) { attempt ->
            try {
                withTimeout(10_000.milliseconds) {
                    checkResult(bridge.msg("setMsgRead", peer), "setMsgRead")
                }
                return
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (attempt == 2) {
                    log.warn("QQNative 自动已读失败，会话 {}：{}", peer.peerUid, error.message)
                } else {
                    delay(((attempt + 1) * 1000).milliseconds)
                }
            }
        }
    }
}
