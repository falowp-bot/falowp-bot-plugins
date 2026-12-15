package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailureSource
import com.blr19c.falowp.bot.system.web.serviceFailure
import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.databind.JsonNode

/**
 * Telegram 用户，用户名为可选字段
 */
data class TelegramUser(
    val id: Long,
    @param:JsonProperty("first_name") val firstName: String,
    @param:JsonProperty("last_name") val lastName: String? = null,
    val username: String? = null,
    @param:JsonProperty("is_bot") val bot: Boolean = false
) {
    val displayName: String
        get() = listOfNotNull(firstName, lastName).joinToString(" ").trim()
            .ifBlank { username.orEmpty() }.ifBlank { id.toString() }
}

/**
 * 会话标识，群组和频道保留 Telegram 返回的负数 ID
 */
data class TelegramChat(val id: Long, val type: String, val title: String? = null, val username: String? = null)

/**
 * 消息原文及常用字段，保留原始节点以支持插件读取其他消息类型
 */
class TelegramMessage(val raw: JsonNode) {
    val id: Long = raw.path("message_id").asLong()
    val chat: TelegramChat = raw.path("chat").decode()
    val sender: TelegramUser? = raw.path("from").takeIf { it.isObject }?.decode<TelegramUser>()
    val text: String = raw.get("text")?.asString() ?: raw.path("caption").asString("")
    val threadId: Long? = raw.path("message_thread_id").takeIf { it.isIntegralNumber }?.asLong()
    val directTopicId: Long? = raw.path("direct_messages_topic").path("topic_id").takeIf { it.isIntegralNumber }?.asLong()

    /**
     * 按需读取原文或媒体说明中的链接
     */
    @Suppress("unused")
    val links: List<TelegramLink> by lazy { readLinks() }

    /**
     * 地点与场所共用坐标，场所额外保留名称和地址
     */
    val location: TelegramLocation? by lazy { readLocation(raw) }

    /**
     * 联系人名片
     */
    val contact: TelegramContact? by lazy { raw.get("contact")?.let { readContact(it) } }

    /**
     * 仅论坛话题沿用消息线程，普通引用消息不创建话题
     */
    fun target(reference: Boolean = false): TelegramTarget = TelegramTarget(
        chat.id, threadId?.takeIf { raw.path("is_topic_message").asBoolean(false) },
        id.takeIf { reference && it > 0 }, directTopicId, raw.get("business_connection_id")?.asString()
    )
}

/**
 * 长轮询更新，未识别的事件也可通过 [raw] 读取
 */
class TelegramUpdate(val raw: JsonNode) {
    val id: Long = raw.path("update_id").asLong()
    val type: String = raw.propertyNames().firstOrNull { it != "update_id" }.orEmpty()
    val payload: JsonNode = raw.path(type)

    /**
     * 仅新收到的普通消息和频道消息进入系统的指令匹配流程
     */
    val message: TelegramMessage?
        get() = if (type == "message" || type == "channel_post") TelegramMessage(payload) else null

    companion object {
        /**
         * Bot API 支持的更新类型，成员变更和回应需要显式订阅
         */
        val types = listOf(
            "message", "edited_message", "channel_post", "edited_channel_post",
            "business_connection", "business_message", "edited_business_message", "deleted_business_messages",
            "guest_message", "message_reaction", "message_reaction_count", "inline_query", "chosen_inline_result",
            "callback_query", "widget_query", "shared_widget_query", "shipping_query", "pre_checkout_query",
            "purchased_paid_media", "poll", "poll_answer", "my_chat_member", "chat_member", "chat_join_request",
            "chat_boost", "removed_chat_boost", "managed_bot", "subscription", "stopped_message_generation"
        )
    }
}

/**
 * Telegram 文件元数据，不包含带令牌的下载地址
 */
data class TelegramFile(
    @param:JsonProperty("file_id") val id: String,
    @param:JsonProperty("file_path") val path: String? = null,
    @param:JsonProperty("file_size") val size: Long? = null
)

/**
 * 多部分请求的二进制文件
 */
class TelegramUpload(val name: String, val bytes: ByteArray) {
    init {
        require(name.isNotBlank() && name.none { it.isISOControl() || it in "\"\\/" }) { "文件名无效" }
        require(bytes.size in 1..UPLOAD_LIMIT) { "上传文件不能为空或超过 50 MiB" }
    }
}

/**
 * Telegram 接口错误，保留状态、重试时间、迁移目标和脱敏后的原因
 */
class TelegramException internal constructor(
    val method: String,
    val code: Int,
    val retryAfter: Long? = null,
    @Suppress("unused")
    val migrateToChatId: Long? = null,
    val reason: String? = null
) : RuntimeException(), CapabilityFailureSource {
    override val failure = if (code == 0) CapabilityFailure(Reason.NETWORK) else serviceFailure(code)

    override val message: String
        get() = "Telegram $method 调用失败，状态码 $code" + (reason?.let { "，$it" } ?: "")
}
