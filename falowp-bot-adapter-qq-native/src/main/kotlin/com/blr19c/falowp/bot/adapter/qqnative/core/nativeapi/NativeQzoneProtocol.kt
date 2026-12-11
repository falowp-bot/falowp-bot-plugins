package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.util.*

/**
 * 校验空间协议字段，保留未知动态和原始标识
 */
internal object NativeQzoneProtocol {
    fun response(value: JsonNode): JsonNode {
        check(value.isObject && value.path("retcode").isIntegralNumber && value.i("retcode") == 0) {
            "QQ 空间请求失败，状态码 ${value.path("retcode").takeIf { it.isIntegralNumber } ?: "缺失"}"
        }
        return value.path("data").also { check(it.isObject) { "QQ 空间响应缺少 data" } }
    }

    fun uin(value: String): String = value.also {
        require(Regex("[1-9][0-9]{0,19}").matches(it)) { "QQ 号无效" }
    }

    fun encode(value: JsonNode): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(mapper.writeValueAsBytes(value))

    fun decode(value: String): JsonNode {
        require(value.length <= 350_000) { "空间操作上下文过大" }
        return try {
            mapper.readTree(Base64.getUrlDecoder().decode(value))
        } catch (_: Exception) {
            throw IllegalArgumentException("空间操作上下文无效，请重新查询")
        }
    }

    fun reference(value: JsonNode): QQNativeQzoneReference = Json.convertValue<QQNativeQzoneReference>(value).also {
        wire(it)
    }

    fun wire(value: QQNativeQzoneReference): JsonNode {
        val ref = decode(value.context)
        val union = ref.path("union_id")
        require(union.isObject && listOf("uf_key", "ugc_id", "feed_id", "serialized_data").any {
            union.path(it).isString && union.s(it).isNotBlank()
        }) { "空间动态缺少有效标识，请重新查询" }
        require(mapper.writeValueAsBytes(ref).size <= 65536) { "空间动态引用过大" }
        return ref
    }

    fun user(value: JsonNode): QQNativeQzoneUser? = value.s("uin").takeIf { it.isNotBlank() }?.let {
        QQNativeQzoneUser(it, value.s("uid").takeIf(String::isNotBlank), value.s("nick").takeIf(String::isNotBlank))
    }

    fun parts(value: JsonNode): List<QQNativeQzoneContent> = if (!value.isArray) emptyList() else value.toList().map {
        QQNativeQzoneContent(
            it.path("type").asInt(-1), it.get("content")?.asString(), it.get("name")?.asString(),
            it.get("uin")?.asString(), it.get("url")?.asString()
        )
    }

    private fun content(parts: List<QQNativeQzoneContent>): String? {
        val values = parts.map { (val type, val text, val name) ->
            when (type) {
                0, 2, 4 -> text
                1 -> name?.let { "@$it" }
                5 -> name
                3 -> ""
                else -> null
            }
        }
        return if (values.any { it == null }) null else values.joinToString("")
    }

    fun feed(value: JsonNode, accountId: String = ""): QQNativeQzoneFeed {
        check(value.isObject) { "QQ 空间动态格式异常" }
        val common = value.path("cell_common")
        val union = common.path("union_id")
        val author = user(value.path("cell_user_info").path("user"))
        val extension = union.path("ext_ids").toList().firstOrNull { it.i("ext_id_type") == 5 }
        val postId = extension?.let { row ->
            listOf("str", "unsigned_numeric", "numeric").firstNotNullOfOrNull {
                row.get(it)?.asString()?.takeIf(String::isNotBlank)
            }
        } ?: union.s("ugc_id")
            .takeIf { it.isNotBlank() && (common.i("app_id") == 311 || common.i("feed_sub_type") == 1) }
        val context = j(
            obj(
                "union_id" to union, "cell_feed_transfer" to value.get("cell_feed_transfer"),
                "domain" to common.path("domain_type").asInt(1).coerceIn(1, 3), "like_key" to common.get("cur_like_key")
            )
        )
        val ref = QQNativeQzoneReference(accountId, author?.id, postId, encode(context)).let {
            try {
                wire(it); it
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val parts = parts(value.path("cell_summary").path("summary"))
        val media = value.path("cell_media").path("media_items").toList().map { item ->
            val image = item.path("image")
            val variants = image.path("photo_url").toList()
            val url = listOf(6, 0, 1, 5).firstNotNullOfOrNull { spec ->
                variants.firstOrNull { it.i("spec") == spec }?.path("url")?.s("url")?.takeIf(String::isNotBlank)
            } ?: image.path("default_url").s("url").takeIf(String::isNotBlank)
            QQNativeQzoneMedia(
                item.path("type").asInt(-1),
                if (item.i("type") == 0) url else item.path("video").get("url")?.asString(),
                if (item.i("type") == 0) url else item.path("video").path("cover").get("url")?.asString(),
                image.get("width")?.asInt(),
                image.get("height")?.asInt()
            )
        }
        return QQNativeQzoneFeed(
            author,
            if (value.path("cell_summary").path("summary").isArray) content(parts) else null,
            common.get("time")?.asString()?.toLongOrNull(),
            ref,
            parts,
            media,
            value.path("cell_like").get("num")?.asString()?.toLongOrNull(),
            value.path("cell_comment").get("num")?.asString()?.toLongOrNull(),
            value.path("cell_like").get("liked")?.takeIf { it.isBoolean }?.asBoolean()
        )
    }

    fun comment(value: JsonNode, reference: QQNativeQzoneReference? = null): QQNativeQzoneComment {
        check(
            value.isObject && (value.path("id").isString || value.path("id").isIntegralNumber) && value.s("id")
                .isNotBlank()
        ) {
            "QQ 空间评论缺少标识"
        }
        val parts = parts(value.path("content"))
        return QQNativeQzoneComment(
            value.s("id"), user(value.path("user")), content(parts), parts,
            value.get("reply_num")?.asString()?.toLongOrNull(), encode(value), reference
        )
    }

    fun text(value: String): List<Map<String, Any?>> {
        require(value.isNotBlank() && value.length <= 2000) { "空间正文必须为 1 至 2000 字" }
        return listOf(
            obj(
                "content" to value, "media_items" to emptyList<Any>(), "name" to "", "type" to 0,
                "uid" to "", "uin" to "", "url" to "", "who" to 0
            )
        )
    }

    fun next(data: JsonNode, previous: String = "", field: String = "attach_info"): String? {
        require(!data.has("has_more") || data.path("has_more").isBoolean) { "空间分页状态无效" }
        if (!data.path("has_more").asBoolean(false)) return null
        return data.s(field).also {
            check(it.isNotBlank() && it.length <= 8192 && it != previous) { "空间分页游标缺失或未推进" }
        }
    }
}
