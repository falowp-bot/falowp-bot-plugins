@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.comment

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.*
import com.blr19c.falowp.bot.plugins.bili.api.video.VideoId
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode

/**
 * 评论读取与交互,使用新版WBI游标,写操作不自动重试
 */
class CommentApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 按游标查询主评论
     */
    suspend fun page(options: CommentPageRequest): CommentPage {
        val data = request.read(
            "/x/v2/reply/wbi/main", options.target.parameters() + parameters(
                "mode" to options.order.value, "plat" to 1,
                "pagination_str" to Json.toJsonString(mapOf("offset" to options.offset))
            ), signed = true
        )
        val cursor = data.path("cursor")
        val end = cursor.path("is_end")
        if (!end.isBoolean) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val next = cursor.path("pagination_reply").path("next_offset").asString("").takeIf(String::isNotBlank)
        if (!end.asBoolean() && next == null) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val top = data.path("top")
        val pinned = if (data.path("top_replies").isArray) comments(data.path("top_replies")) else
            listOf("upper", "admin", "vote").mapNotNull { key ->
                top.path(key).takeIf(JsonNode::isObject)?.let { decodeResponse<BiliComment>(it) }
            }
        return CommentPage(
            comments(data.path("replies")), pinned, comments(data.path("hots")), next,
            !end.asBoolean(), cursor.path("all_count").takeIf(JsonNode::isIntegralNumber)?.asLong()
        )
    }

    /**
     * 查询评论的回复列表
     */
    suspend fun replies(
        target: CommentTarget,
        root: String,
        page: PageRequest = PageRequest()
    ): PageResult<BiliComment> {
        requireId(root)
        require(page.size <= 20)
        val data = request.read(
            "/x/v2/reply/reply",
            target.parameters() + parameters("root" to root, "pn" to page.number, "ps" to page.size)
        )
        return PageResult(
            comments(data.path("replies")),
            page,
            data.path("page").path("count").takeIf(JsonNode::isIntegralNumber)?.asLong()
        )
    }

    /**
     * 通过楼中楼接口查询指定根评论
     */
    suspend fun detail(target: CommentTarget, root: String): BiliComment {
        requireId(root)
        val data = request.read(
            "/x/v2/reply/reply", target.parameters() + parameters("root" to root, "pn" to 1, "ps" to 1)
        )
        val comment = decodeResponse<BiliComment>(data.path("root"))
        if (comment.rpid != root || comment.oid != target.oid) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return comment
    }

    /**
     * 在创作中心搜索本人视频收到的评论,可指定稿件BV号
     */
    suspend fun search(
        keyword: String, page: PageRequest = PageRequest(), video: VideoId.Bv? = null
    ): PageResult<BiliComment> {
        require(keyword.isNotBlank())
        val data = request.read(
            "/x/v2/reply/up/fulllist", parameters(
                "keyword" to keyword, "type" to 1, "order" to 1, "filter" to -1, "bvid" to video?.value,
                "pn" to page.number, "ps" to page.size, "charge_plus_filter" to false
            ), authenticated = true
        )
        return PageResult(comments(data.path("list")), page, data.path("page").requiredInt("total").toLong())
    }

    /**
     * 查询评论总数
     */
    suspend fun count(target: CommentTarget): Int =
        request.read("/x/v2/reply/count", target.parameters()).requiredInt("count")

    /**
     * 发布或回复评论,配图使用dynamic.uploadImage返回的图片
     */
    suspend fun add(options: AddCommentRequest): AddedComment = decodeResponse(
        request.write(
            "/x/v2/reply/add",
            options.target.parameters() + parameters(
                "message" to options.message, "root" to options.root,
                "parent" to options.parent, "plat" to 1,
                "pictures" to options.images.takeIf { it.isNotEmpty() }?.let { images ->
                    Json.toJsonString(images.map { it.body() })
                }
            )
        )
    )

    /**
     * 删除评论,权限由平台校验
     */
    suspend fun delete(target: CommentTarget, rpid: String) {
        action("del", target, rpid)
    }

    /**
     * 点赞或取消赞
     */
    suspend fun like(target: CommentTarget, rpid: String, liked: Boolean = true) {
        action("action", target, rpid, liked)
    }

    /**
     * 点踩或取消踩
     */
    suspend fun dislike(target: CommentTarget, rpid: String, disliked: Boolean = true) {
        action("hate", target, rpid, disliked)
    }

    /**
     * 置顶或取消置顶,需要评论区管理权限
     */
    suspend fun pin(target: CommentTarget, rpid: String, pinned: Boolean = true) {
        action("top", target, rpid, pinned)
    }

    private suspend fun action(name: String, target: CommentTarget, rpid: String, enabled: Boolean? = null) {
        requireId(rpid)
        request.write(
            "/x/v2/reply/$name",
            target.parameters() + parameters("rpid" to rpid, "action" to enabled?.let { if (it) 1 else 0 })
        )
    }

    private fun comments(node: JsonNode): List<BiliComment> = when {
        node.isNull || node.isMissingNode -> emptyList()
        node.isArray -> decodeResponse(node)
        else -> throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    }
}

private fun CommentTarget.parameters() = parameters("oid" to oid, "type" to type)
