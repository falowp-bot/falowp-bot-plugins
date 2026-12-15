package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.adapterConfigProperty
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import tools.jackson.databind.JsonNode
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

/**
 * 收到即读或回复后已读。旧配置 true 对应立即已读，false 对应回复后已读
 */
internal enum class AutoReadMode {
    IMMEDIATE, ON_REPLY;

    companion object {
        fun current(): AutoReadMode = when (adapterConfigProperty("qqNative.autoRead") { ON_REPLY.name }.uppercase()) {
            IMMEDIATE.name, "TRUE" -> IMMEDIATE
            else -> ON_REPLY
        }
    }
}

/**
 * 只记录有新消息的会话，定时推送、发送失败和跨会话发送不确认其他会话的消息
 * 同一会话合并回执，已读失败不影响发送结果
 */
internal class NativeReadReceipts(
    private val bridge: NativeBridge,
    scope: CoroutineScope,
    private val account: JsonNode,
    private val available: () -> Boolean
) : Log {
    private val awaiting = linkedSetOf<Peer>()
    private val pending = linkedSetOf<Peer>()
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val processing = scope.launch(start = CoroutineStart.LAZY) {
        for (ignored in signal) {
            val peers = synchronized(this@NativeReadReceipts) { pending.toList().also { pending.clear() } }
            peers.forEach { mark(it) }
        }
    }

    fun start() {
        processing.start()
    }

    @Synchronized
    fun receive(rows: List<JsonNode>) {
        val immediate = AutoReadMode.current() == AutoReadMode.IMMEDIATE
        for (row in rows) {
            val type = row.i("chatType")
            val uid = row.s("peerUid")
            if (type !in 1..2 || uid.isBlank()) continue
            if (row.s("senderUid").isNotBlank() && row.s("senderUid") == account.s("uid")) continue
            if (row.s("senderUin") == account.s("id")) continue
            val peer = Peer(type, uid)
            awaiting.remove(peer)
            if (immediate) {
                pending.add(peer)
            } else {
                // 排队期间又收到新消息，等待下一次回复，避免将后到的消息一起读掉
                pending.remove(peer)
                awaiting.add(peer)
                if (awaiting.size > 1024) awaiting.remove(awaiting.first())
            }
        }
        if (pending.isNotEmpty()) signal.trySend(Unit)
    }

    @Synchronized
    fun replied(peer: Peer) {
        if (awaiting.remove(peer) && pending.add(peer)) signal.trySend(Unit)
    }

    private suspend fun mark(peer: Peer) {
        repeat(3) { attempt ->
            if (!available() || synchronized(this) { peer in awaiting }) return
            try {
                withTimeout(10_000.milliseconds) {
                    checkResult(bridge.msg("setMsgRead", peer), "setMsgRead")
                }
                return
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (error !is IOException && error !is TimeoutCancellationException) return
                if (attempt == 2) {
                    log().warn("QQNative 自动已读失败，原因={}", error.javaClass.simpleName)
                } else {
                    delay(((attempt + 1) * 1000).milliseconds)
                }
            }
        }
    }
}
