package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeContacts
import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.message.*
import tools.jackson.databind.JsonNode

/**
 * 校验账号绑定，将联系人、消息和扩展请求交给会话队列
 */
internal class NativeAccount(
    private val contacts: NativeContacts,
    private val messages: NativeMessages,
    private val delivery: NativeDelivery,
    private val extensions: NativeExtensions,
    private val requests: NativeRequestQueue,
    private val checkActive: () -> Unit
) : QQNativeContacts, QQNativeMessages {
    override suspend fun groups(): List<QQNativeConversation.Group> = request {
        contacts.groups().map { QQNativeConversation.Group(it) }
    }

    override suspend fun contains(id: String): Boolean = request { contacts.has(id) }

    override suspend fun send(
        to: QQNativeConversation, vararg chains: QQNativeOutgoingChain,
        replyTo: QQNativeMessage?, forward: Boolean
    ): List<QQNativeMessageReceipt> = request {
        messages.send(to, chains.toList(), replyTo, forward).map { it.receipt() }
    }

    private suspend fun peer(conversation: QQNativeConversation) =
        messages.peer(conversation is QQNativeConversation.Group, conversation.id)

    override suspend fun forward(
        from: QQNativeConversation, to: QQNativeConversation, receipts: List<QQNativeMessageReceipt>
    ): QQNativeMessageReceipt = request {
        require(receipts.isNotEmpty()) { "合并转发缺少消息" }
        delivery.forward(peer(from), peer(to), receipts.map { it.id }).receipt()
    }

    override suspend fun sendForwardCard(
        from: QQNativeConversation, id: String, to: QQNativeConversation, style: QQNativeForwardCardStyle
    ): QQNativeMessageReceipt = request {
        delivery.named(peer(from), id, peer(to), j(style)).receipt()
    }

    override suspend fun readForward(
        from: QQNativeConversation, rootId: String, parentId: String
    ): List<QQNativeMessage> = request {
        delivery.read(peer(from), rootId, parentId).map { messages.decode(it).message(messages.attachments) }
    }

    override suspend fun resolve(message: QQNativeMessage, reply: QQNativeReceivedPart.Reply): QQNativeMessage? =
        request {
            if (reply.embedded) return@request reply.original
            messages.reference(message, reply)?.message(messages.attachments)
        }

    suspend fun expand(operation: String, parameters: Map<String, Any?>): JsonNode {
        val input = j(parameters)
        return request { extensions.call(operation, input) }
    }

    private suspend fun <T> request(block: suspend () -> T): T {
        checkActive()
        return requests.execute {
            checkActive()
            block()
        }
    }
}
