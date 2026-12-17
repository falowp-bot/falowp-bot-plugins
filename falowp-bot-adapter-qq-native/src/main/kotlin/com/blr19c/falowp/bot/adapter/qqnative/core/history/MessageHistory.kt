package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.mapper
import tools.jackson.databind.JsonNode
import java.security.MessageDigest

/**
 * 历史记录使用账号、会话和消息 ID 共同定位，避免不同账号或会话中的消息 ID 冲突
 */
internal data class HistoryKey(val account: String, val chatType: Int, val peer: String, val message: String) {
    val hash: String
        get() = MessageDigest.getInstance("SHA-256")
            .digest(mapper.writeValueAsBytes(listOf(account, chatType.toString(), peer, message)))
            .joinToString("") { "%02x".format(it) }
}

/**
 * 清理范围必须包含原生会话标识，私聊使用 UID，群聊使用群号
 */
internal data class HistoryScope(val account: String, val chatType: Int, val peer: String) {
    init {
        require(account.isNotBlank() && chatType in 1..2 && peer.isNotBlank())
    }

    operator fun contains(key: HistoryKey) = key.account == account && key.chatType == chatType && key.peer == peer
}

/**
 * 按账号及会话隔离的消息原文存储接口
 */
internal interface MessageHistory {
    suspend fun clear(scope: HistoryScope)
    suspend fun get(key: HistoryKey): JsonNode?
    suspend fun put(key: HistoryKey, message: JsonNode)

    /**
     * 在当前账号内查找消息所属会话，保留冲突结果供调用方校验
     */
    suspend fun find(account: String, message: String): List<HistoryKey>
}

/**
 * 容量受限的内存原文缓存；读写时复制节点以隔离调用方修改
 */
internal class MemoryMessageHistory(private val capacity: Int = 8192) : MessageHistory {
    private val entries = linkedMapOf<HistoryKey, JsonNode>()
    override suspend fun clear(scope: HistoryScope) {
        synchronized(entries) { entries.keys.removeIf { it in scope } }
    }

    override suspend fun find(account: String, message: String): List<HistoryKey> = synchronized(entries) {
        entries.keys.filter { (val keyAccount = account, val keyMessage = message) ->
            keyAccount == account && keyMessage == message
        }
    }

    override suspend fun get(key: HistoryKey): JsonNode? = synchronized(entries) { entries[key]?.deepCopy() }
    override suspend fun put(key: HistoryKey, message: JsonNode) = synchronized(entries) {
        entries.remove(key)
        entries[key] = message.deepCopy()
        if (entries.size > capacity) entries.remove(entries.keys.first())
        Unit
    }
}
