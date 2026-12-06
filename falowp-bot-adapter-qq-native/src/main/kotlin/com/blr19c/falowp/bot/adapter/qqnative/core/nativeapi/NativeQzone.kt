package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import tools.jackson.databind.JsonNode
import com.blr19c.falowp.bot.system.json.Json
import java.time.Instant
import java.util.UUID

/**
 * 空间扩展调度，分页状态按账号实例及查询范围隔离
 */
internal class NativeQzone(
    private val account: JsonNode,
    private val resolveUid: suspend (String) -> String,
    private val request: suspend (QzoneRoute, JsonNode) -> JsonNode,
    private val now: () -> Long = System::currentTimeMillis
) {
    private data class Cursor(
        val scope: String, val attach: String, val created: Long,
        val refresh: String = "", val lastUnion: JsonNode? = null,
        val reference: QQNativeQzoneReference? = null
    )

    private val cursors = linkedMapOf<String, Cursor>()
    private val self get() = NativeQzoneProtocol.uin(account.s("id"))
    private fun user() = obj("uin" to self, "uid" to account.s("uid"), "nick" to account.s("nickname"))

    private fun cursor(args: JsonNode, scope: String): Cursor? {
        val token = args.get("cursor")?.takeUnless { it.isNull } ?: return null
        return synchronized(cursors) {
            val value = cursors[token.asString()]
            require(value != null && value.scope == scope && now() - value.created in 0 until 600_000) {
                "空间游标无效或已过期，请重新查询第一页"
            }
            value
        }
    }

    private fun save(value: Cursor): String = synchronized(cursors) {
        cursors.entries.removeIf { now() - it.value.created >= 600_000 }
        while (cursors.size >= 128) cursors.remove(cursors.keys.first())
        UUID.randomUUID().toString().also { cursors[it] = value }
    }

    private fun params(ref: QQNativeQzoneReference) = obj(
        "union_id" to NativeQzoneProtocol.wire(ref).path("union_id"),
        "cell_feed_transfer" to NativeQzoneProtocol.wire(ref).get("cell_feed_transfer")
    )

    private suspend fun detail(ref: QQNativeQzoneReference) = request(
        QzoneRoute.DETAIL,
        j(
            params(ref) + obj(
                "feed_action_domain_type" to NativeQzoneProtocol.wire(ref).path("domain").asInt(1),
                "from_page" to 1
            )
        )
    )

    private fun detailFeed(data: JsonNode): JsonNode = data.path("feed").path("feed").also {
        check(it.isObject) { "QQ 空间未返回动态详情，内容可能不可访问或已删除" }
    }

    private suspend fun feeds(operation: String, args: JsonNode): JsonNode {
        val friends = operation == "qzone_friends"
        val target = args.get("userId")?.takeUnless { it.isNull }?.asString() ?: self
        NativeQzoneProtocol.uin(target)
        val scope = "$operation:$target"
        val previous = cursor(args, scope)
        val refresh = previous?.refresh ?: "${self}_${now()}"
        val body = if (friends) obj(
            "refresh_id" to refresh, "attach_info" to (previous?.attach ?: ""),
            "last_client_feed_union_id" to previous?.lastUnion
        )
        else obj(
            "host_uid" to resolveUid(target), "host_uin" to target,
            "attach_info" to (previous?.attach ?: ""), "feed_action_domain_type" to 1
        )
        val data = request(if (friends) QzoneRoute.FRIENDS else QzoneRoute.POSTS, j(body))
        check(data.path("feeds").isArray) { "QQ 空间未返回动态列表" }
        val rows = data.path("feeds").toList().map { NativeQzoneProtocol.feed(it.path("feed"), self) }
        val attach = NativeQzoneProtocol.next(data, previous?.attach ?: "")
        val last = data.path("feeds").toList().asReversed().firstNotNullOfOrNull {
            val raw = it.path("feed")
            if (raw.path("cell_common").i("feed_type") == 3) null
            else NativeQzoneProtocol.feed(raw, self).reference?.let { ref ->
                NativeQzoneProtocol.wire(ref).path("union_id")
            }
        } ?: previous?.lastUnion
        val next = attach?.let { save(Cursor(scope, it, now(), refresh, last)) }
        return j(QQNativeQzoneFeedPage(rows, next, QQNativeQzoneFeedQuery(self, target, friends)))
    }

    private fun parentComment(args: JsonNode, ref: QQNativeQzoneReference): JsonNode {
        val comment = Json.convertValue<QQNativeQzoneComment>(args.path("comment"))
        require(comment.reference == ref) { "评论与目标动态不匹配，请使用查询返回的评论" }
        return NativeQzoneProtocol.decode(comment.context).also {
            require(it.s("id") == comment.id) { "评论标识与上下文不匹配" }
        }
    }

    private suspend fun comments(operation: String, args: JsonNode, ref: QQNativeQzoneReference): JsonNode {
        val replies = operation == "qzone_replies"
        val parent = if (replies) parentComment(args, ref) else null
        val scope =
            "$operation:${mapper.writeValueAsString(ref)}:${parent?.let { mapper.writeValueAsString(it) } ?: ""}"
        val previous = cursor(args, scope)
        var current = previous?.reference ?: ref
        val data: JsonNode
        val rows: JsonNode
        val initial = previous?.attach ?: parent?.s("reply_attach_info") ?: ""
        if (replies) {
            data = request(
                QzoneRoute.REPLIES, j(
                    params(current) + obj(
                        "cur_comment" to parent,
                        "comment_attach_info" to "", "reply_attach_info" to initial, "page_size" to 20
                    )
                )
            )
            rows = data.path("replys")
        } else if (previous == null) {
            data = detail(ref)
            val feed = detailFeed(data)
            current = NativeQzoneProtocol.feed(feed, self).reference ?: ref
            val cell = feed.path("cell_comment")
            check(cell.isMissingNode || cell.isObject) { "QQ 空间评论对象格式异常" }
            rows = cell.path("comments")
        } else {
            data = request(QzoneRoute.COMMENTS, j(params(current) + obj("attach_info" to initial)))
            val cell = data.path("cell_comment")
            check(cell.isMissingNode || cell.isObject) { "QQ 空间评论对象格式异常" }
            rows = cell.path("comments")
        }
        val ended = data.path("has_more").isBoolean && !data.path("has_more").asBoolean()
        val initialDetail = !replies && previous == null && !data.path("has_more").asBoolean(false)
        check(rows.isArray || (rows.isMissingNode && (ended || initialDetail))) {
            "QQ 空间评论列表格式异常"
        }
        val attach = NativeQzoneProtocol.next(data, initial, if (replies) "reply_attach_info" else "attach_info")
        val nextScope =
            "$operation:${mapper.writeValueAsString(current)}:${parent?.let { mapper.writeValueAsString(it) } ?: ""}"
        val next = attach?.let { save(Cursor(nextScope, it, now(), reference = current)) }
        return j(
            QQNativeQzoneCommentPage(
                current,
                rows.toList().map { NativeQzoneProtocol.comment(it, current) },
                next,
                parent?.let { NativeQzoneProtocol.comment(it, current) })
        )
    }

    private suspend fun publish(args: JsonNode): JsonNode {
        val text = NativeQzoneProtocol.text(args.s("content"))
        val flag = args.i("visibility")
        val visibility = requireNotNull(QQNativeQzoneVisibility.entries.find { it.flag == flag }) { "空间可见范围无效" }
        val targets = args.path("userIds").toList().map { NativeQzoneProtocol.uin(it.asString()) }
        val right = obj("flag" to listOf(flag)) + when (visibility) {
            QQNativeQzoneVisibility.SELECTED_FRIENDS, QQNativeQzoneVisibility.EXCLUDE_FRIENDS -> {
                require(targets.isNotEmpty()) { "指定可见范围需要好友 QQ 号" }
                obj((if (visibility == QQNativeQzoneVisibility.SELECTED_FRIENDS) "white_uins" else "black_uins") to targets)
            }

            QQNativeQzoneVisibility.PUBLIC, QQNativeQzoneVisibility.FRIENDS, QQNativeQzoneVisibility.SELF -> {
                require(targets.isEmpty()) { "当前可见范围不接受好友列表" }
                emptyMap()
            }
        }
        val key = "${self}_${now()}_${UUID.randomUUID()}"
        val body = obj(
            "from" to 3, "feed" to obj(
                "cell_common" to obj(
                    "time" to Instant.ofEpochMilli(now()).epochSecond, "client_key" to key,
                    "feed_type" to 1, "feed_sub_type" to 1, "feed_biz_type" to 0,
                    "union_id" to obj("uf_key" to key, "ugc_id" to key, "feed_id" to key)
                ),
                "cell_user_info" to obj("user" to user()), "cell_summary" to obj("summary" to text),
                "cell_permission" to obj("right" to right)
            )
        )
        val result = NativeQzoneProtocol.feed(request(QzoneRoute.PUBLISH, j(body)).path("feed"), self)
        check(result.reference != null) { "QQ 空间发表结果缺少标识，请查询列表确认，勿直接重试" }
        val postId = checkNotNull(result.reference.postId) { "QQ 空间未返回说说 ID，请查询发表结果" }
        return j(
            QQNativeQzonePost(
                QQNativeQzonePostReference(self, self, postId),
                args.s("content"),
                emptyList(),
                visibility,
                targets,
                result.time
            )
        )
    }

    suspend fun call(operation: String, args: JsonNode): JsonNode {
        if (operation == "qzone_friends" || operation == "qzone_posts") return feeds(operation, args)
        if (operation == "qzone_publish") return publish(args)
        val ref = NativeQzoneProtocol.reference(args.path("reference"))
        require(ref.accountId == self) { "空间动态属于其他账号，请重新查询" }
        return when (operation) {
            "qzone_detail" -> j(NativeQzoneProtocol.feed(detailFeed(detail(ref)), self))
            "qzone_comments", "qzone_replies" -> comments(operation, args, ref)
            "qzone_like" -> {
                require(
                    !NativeQzoneProtocol.wire(ref).s("like_key").isNullOrBlank()
                ) { "动态缺少点赞标识，请重新查询详情" }
                require(args.path("enabled").isBoolean) { "点赞状态无效" }
                val route = if (args.path("enabled").asBoolean()) QzoneRoute.LIKE else QzoneRoute.UNLIKE
                val data = request(
                    route,
                    j(params(ref) + obj("like_key" to NativeQzoneProtocol.wire(ref).s("like_key"), "like_type" to 1))
                )
                check(data.path("like").isObject) { "QQ 空间未确认点赞结果，请先查询状态" }
                j(null)
            }

            "qzone_comment", "qzone_reply" -> {
                val text = NativeQzoneProtocol.text(args.s("content"))
                val reply = operation == "qzone_reply"
                val payload = if (reply) {
                    val parent = parentComment(args, ref)
                    NativeQzoneProtocol.uin(parent.path("user").s("uin"))
                    params(ref) + obj(
                        "comment" to parent,
                        "reply" to obj("content" to text, "target_user" to parent.path("user"), "user" to user())
                    )
                } else params(ref) + obj("comment" to obj("user" to user(), "content" to text))
                val data = request(if (reply) QzoneRoute.REPLY else QzoneRoute.COMMENT, j(payload))
                j(NativeQzoneProtocol.comment(data.path(if (reply) "reply" else "comment"), ref))
            }

            else -> error("未知 QQ 空间操作")
        }
    }
}
