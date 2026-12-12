package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentTarget
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 动态协议转换,不承担插件摘要或消息排版
 */
internal object DynamicParser {
    fun parse(item: JsonNode, depth: Int = 0): BiliDynamic {
        if (depth > 16) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val id = item.requiredText("id_str")
        val type = item.requiredText("type")
        val modules = item.path("modules")
        val author = modules.path("module_author")
        val stat = modules.path("module_stat")
        return BiliDynamic(
            id, type,
            author.takeIf { it.path("mid").isIntegralNumber || it.path("mid").isString }?.let {
                DynamicAuthor(it.requiredText("mid"), it.path("name").asString(""), it.path("face").asString(""))
            }, content(modules.path("module_dynamic"), type), author.path("pub_ts").asLong(0),
            "https://t.bilibili.com/$id", DynamicStatistics(
                stat.path("like").path("count").asLong(0),
                stat.path("comment").path("count").asLong(0), stat.path("forward").path("count").asLong(0),
                stat.path("like").path("status").asBoolean(false)
            ),
            item.path("orig").takeIf(JsonNode::isObject)?.let { parse(it, depth + 1) },
            modules.path("module_tag").path("text").asString("") == "置顶", item,
            commentTarget(item.path("basic"))
        )
    }

    /**
     * 评论区标识随动态类型变化,以平台返回的目标为准
     */
    private fun commentTarget(basic: JsonNode): CommentTarget? {
        val oid = basic.path("comment_id_str").asString("")
        val type = basic.path("comment_type").asInt(0)
        if (type <= 0 || !oid.matches(Regex("[1-9][0-9]{0,19}"))) return null
        return CommentTarget(oid, type)
    }

    /**
     * 转发列表中的card是单独编码的JSON字符串
     */
    fun reposts(data: JsonNode): DynamicRepostPage {
        val more = when (data.path("has_more").asString("")) {
            "true", "1" -> true
            "false", "0" -> false
            else -> throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
        val nodes = data.path("items")
        if (!nodes.isArray && !nodes.isNull) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val items = nodes.toList().map { item ->
            val desc = item.path("desc")
            val user = desc.path("user_profile").path("info")
            val author =
                DynamicAuthor(desc.requiredText("uid"), user.path("uname").asString(""), user.path("face").asString(""))
            val card = try {
                Json.readJsonNode(item.requiredText("card"))
            } catch (_: Exception) {
                throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            }
            val id = desc.path("dynamic_id_str").asString("").ifBlank { desc.requiredText("dynamic_id") }
            DynamicRepost(id, author, card.path("item").path("content").asString(""), desc.path("timestamp").asLong(0))
        }
        val offset = data.path("offset").asString("").takeIf { it.isNotBlank() }
        return DynamicRepostPage(items, more, offset, data.requiredInt("total"))
    }

    private fun content(node: JsonNode, type: String): DynamicContent {
        val text = node.path("desc").path("text").asString("")
        val major = node.path("major")
        return when {
            major.path("archive").isObject -> {
                val video = major.path("archive")
                DynamicContent.Video(
                    text, DynamicVideo(
                        video.path("aid").asString("").ifBlank { null },
                        video.path("bvid").asString("").ifBlank { null },
                        video.path("title").asString(""),
                        video.path("desc").asString(""),
                        video.path("cover").asString(""),
                        video.path("jump_url").asString("")
                    )
                )
            }

            major.path("draw").isObject -> DynamicContent.Gallery(
                text,
                pictures(major.path("draw").path("items"), "src")
            )

            major.path("opus").isObject -> {
                val opus = major.path("opus")
                DynamicContent.Article(
                    opus.path("title").asString(""), opus.path("summary").path("text").asString(text),
                    pictures(opus.path("pics"), "url"), opus.path("jump_url").asString("")
                )
            }

            major.path("article").isObject -> {
                val article = major.path("article")
                DynamicContent.Article(
                    article.path("title").asString(""),
                    article.path("desc").asString(text),
                    article.path("covers").toList().map { DynamicPicture(it.asString()) },
                    article.path("jump_url").asString("")
                )
            }

            major.path("live_rcmd").isObject -> {
                val raw = major.path("live_rcmd").path("content")
                val info = try {
                    (if (raw.isString) Json.readJsonNode(raw.asString()) else raw).path("live_play_info")
                } catch (_: Exception) {
                    throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
                }
                DynamicContent.Live(
                    text, info.path("room_id").asString("").ifBlank { null },
                    info.path("title").asString(""), info.path("cover").asString(""), info.path("link").asString("")
                )
            }

            major.path("none").isObject -> DynamicContent.Unavailable(
                major.path("none").path("tips").asString("内容不可见")
            )

            type in setOf("DYNAMIC_TYPE_WORD", "DYNAMIC_TYPE_FORWARD") -> DynamicContent.Text(text)
            else -> DynamicContent.Unknown(type, text, node)
        }
    }

    private fun pictures(node: JsonNode, field: String): List<DynamicPicture> = node.toList().map {
        DynamicPicture(it.requiredText(field), it.path("width").asInt(0), it.path("height").asInt(0))
    }
}
