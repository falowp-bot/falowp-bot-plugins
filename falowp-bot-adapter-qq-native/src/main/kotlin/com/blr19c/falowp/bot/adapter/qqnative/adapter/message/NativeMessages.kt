package com.blr19c.falowp.bot.adapter.qqnative.adapter.message

import com.blr19c.falowp.bot.adapter.qqnative.core.QQNativeAccount
import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMediaType
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeReceivedPart
import com.blr19c.falowp.bot.system.adapterConfigProperty
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotSelf
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.resource.MediaResource
import com.blr19c.falowp.bot.system.systemConfigListProperty
import com.blr19c.falowp.bot.system.systemConfigProperty

/**
 * 将 QQ 原生消息转换为框架接收消息，并映射用户权限、媒体和引用内容
 */
internal object NativeMessages {
    private val administrators by lazy { systemConfigListProperty("administrator") { emptyList() }.toSet() }
    private fun avatar(id: String) = if (id.matches(Regex("[0-9]+")))
        MediaResource.url("https://q1.qlogo.cn/g?b=qq&nk=$id&s=640") else MediaResource.empty()

    fun self(account: QQNativeAccount) = BotSelf.Default(account.id, account.nickname, avatar(account.id))

    fun user(id: String, name: String = id, role: Int = 0): ReceiveMessage.User {
        val permission = when {
            id in administrators -> ApiAuth.ADMINISTRATOR
            role == 3 || role == 4 -> ApiAuth.MANAGER
            else -> ApiAuth.ORDINARY_MEMBER
        }
        return ReceiveMessage.User(id, name, permission, avatar(id))
    }

    fun source(conversation: QQNativeConversation) = ReceiveMessage.Source(
        conversation.id, when (conversation) {
            is QQNativeConversation.Group -> SourceTypeEnum.GROUP
            is QQNativeConversation.Private -> SourceTypeEnum.PRIVATE
        }
    )

    /**
     * 仅对新收到的群消息识别开头的昵称，保留原始消息、引用内容和通知中的消息
     */
    fun receive(message: QQNativeMessage, account: QQNativeAccount): ReceiveMessage {
        val received = decode(message, account)
        if (received.atMe() || received.content.message.isEmpty()) return received
        if (!adapterConfigProperty("qqNative.nicknameAsMention") { "false" }.toBoolean()) return received

        val nickname = systemConfigProperty("nickname") { "" }.trim().ifEmpty { account.nickname.trim() }
        if (nickname.isEmpty() || nickname == account.id) return received
        val text = message.removeNickname(received.content.message, nickname) ?: return received
        val content = received.content.copy(
            message = text,
            at = listOf(user(account.id, account.nickname)) + received.content.at
        )
        return received.copy(content = content)
    }

    /**
     * 只在连续的开头文本中匹配完整称呼，避免跨图片或其他人的提及拼出昵称
     */
    private fun QQNativeMessage.removeNickname(text: String, nickname: String): String? {
        val length = when {
            text.startsWith(nickname) -> nickname.length
            text.startsWith("@$nickname") -> nickname.length + 1
            else -> return null
        }
        val leading = buildString {
            for (part in parts) {
                if (isEmpty() && part is QQNativeReceivedPart.Reply) continue
                if (part !is QQNativeReceivedPart.Text) break
                append(part.value)
            }
        }.trimStart()
        if (leading.length < length) return null
        val next = leading.getOrNull(length) ?: return text.drop(length).trimStart()
        if (!next.isWhitespace() && next !in "，,：:") return null
        return text.drop(length + 1).trimStart()
    }

    fun decode(message: QQNativeMessage, account: QQNativeAccount): ReceiveMessage {
        val parts = message.parts
        val media = parts.filterIsInstance<QQNativeReceivedPart.Attachment>().groupBy { it.type }
        val content = ReceiveMessage.Content(
            parts.filterIsInstance<QQNativeReceivedPart.Text>().joinToString("") { it.value }.trim(),
            media[QQNativeMediaType.VOICE]?.firstOrNull()?.let { (val id, val resource) -> ReceiveMessage.Voice(id, resource) },
            parts.filterIsInstance<QQNativeReceivedPart.Mention>().map { (val id, val name, val role) -> user(id, name, role) },
            media[QQNativeMediaType.IMAGE].orEmpty().map { it.resource } +
                    parts.filterIsInstance<QQNativeReceivedPart.MarketFace>()
                        .mapNotNull { it.url.takeIf(String::isNotBlank)?.let(MediaResource::urlOrEmpty) },
            parts.filterIsInstance<QQNativeReceivedPart.Emoji>().map { (val id, val style, val name) -> Face(id, style, name) } +
                    parts.filterIsInstance<QQNativeReceivedPart.MarketFace>()
                        .map { (val id, val packageId, val name) -> Face(id, packageId, name) },
            media[QQNativeMediaType.VIDEO]?.firstOrNull()?.let { (val id, val thumbnail, val resource, val size) ->
                ReceiveMessage.Video(
                    id,
                    thumbnail ?: MediaResource.empty(),
                    resource,
                    size
                )
            },
            parts.filterIsInstance<QQNativeReceivedPart.Share>().map { (val app, val appId, val appName, val title, val preview, val url) ->
                ReceiveMessage.Share(app, appId, appName, title, MediaResource.urlOrEmpty(preview), url)
            },
            media[QQNativeMediaType.FILE].orEmpty().map { (val id, val name, val resource, val size) ->
                ReceiveMessage.File(id, name.substringAfterLast('.', ""), name, resource, size)
            }
        ) {
            parts.filterIsInstance<QQNativeReceivedPart.Reply>().firstOrNull()?.let { reply ->
                account.messages.resolve(message, reply)?.let { decode(it, account) }
            }
        }
        return ReceiveMessage(
            message.receipt.id, content.toMessageType(), content,
            user(message.receipt.sender, message.nickname, message.role), source(message.conversation), self(account),
            ReceiveMessage.Adapter("QQNative", message)
        )
    }

    fun emoji(id: String): ReceiveMessage.Emoji = NativeEmoji.resolve(id)

    private data class Face(override val id: String, override val type: String, override val display: String) :
        ReceiveMessage.Emoji
}
