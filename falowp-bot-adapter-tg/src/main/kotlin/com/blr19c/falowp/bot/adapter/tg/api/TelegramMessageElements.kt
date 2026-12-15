package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.resource.MediaResource
import tools.jackson.databind.JsonNode
import java.net.URI

/**
 * Telegram 网页链接实体，使用原文中的展示文本
 */
data class TelegramLink(val url: String, val label: String = url) : SendMessage {
    init {
        val uri = URI.create(url)
        require(uri.scheme?.lowercase() in setOf("https", "http") && uri.host != null && uri.userInfo == null) {
            "链接必须为 HTTP 或 HTTPS 地址"
        }
        require(label.isNotBlank()) { "链接文本不能为空" }
    }

    override fun toString(): String = "TelegramLink"
}

/**
 * 经纬度位置。发送场所时名称和地址需同时提供
 */
class TelegramLocation internal constructor(
    val latitude: Double,
    val longitude: Double,
    val title: String? = null,
    val address: String? = null
) {
    override fun toString(): String = "TelegramLocation"
}

/**
 * 联系人名片，日志中不展示姓名和电话号码
 */
class TelegramContact internal constructor(val name: String, val phone: String) {
    override fun toString(): String = "TelegramContact"
}

/**
 * 仅保存资源描述，发送时由当前会话决定是否复用文件标识
 */
internal class TelegramMediaResource(val type: TelegramMediaType, val resource: MediaResource) : SendMessage

/**
 * Telegram 实体使用原文的 UTF-16 偏移量，必须在去除提及前取出链接文字
 */
internal fun TelegramMessage.readLinks(): List<TelegramLink> {
    val key = if (raw.has("text")) "entities" else "caption_entities"
    return raw.path(key).mapNotNull { entity ->
        val start = entity.path("offset").asInt(-1)
        val length = entity.path("length").asInt()
        if (start < 0 || length <= 0 || length > text.length - start) return@mapNotNull null
        val label = text.substring(start, start + length)
        val url = when (entity.path("type").asString()) {
            "url" -> label
            "text_link" -> entity.path("url").asString("")
            else -> return@mapNotNull null
        }
        try {
            TelegramLink(url, label)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

internal fun readLocation(raw: JsonNode): TelegramLocation? {
    val venue = raw.path("venue")
    val point = venue.get("location") ?: raw.get("location") ?: return null
    val latitude = point.path("latitude").takeIf { it.isNumber }?.asDouble() ?: return null
    val longitude = point.path("longitude").takeIf { it.isNumber }?.asDouble() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    val title = venue.path("title").asString("")
    val address = venue.path("address").asString("")
    if (title.isBlank() || address.isBlank()) return TelegramLocation(latitude, longitude)
    return TelegramLocation(latitude, longitude, title, address)
}

internal fun readContact(node: JsonNode): TelegramContact? {
    val first = node.path("first_name").asString("")
    val last = node.path("last_name").asString("")
    val phone = node.path("phone_number").asString("")
    val name = "$first $last".trim()
    if (name.isBlank() || phone.isBlank()) return null
    return TelegramContact(name, phone)
}
