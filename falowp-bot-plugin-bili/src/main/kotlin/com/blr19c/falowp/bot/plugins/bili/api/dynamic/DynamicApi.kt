@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * 动态空间、首页和详情,不自动遍历历史或产生订阅行为
 */
class DynamicApi internal constructor(private val request: BiliRequestExecutor) {
    private val repostsGuard = BiliQueryGuard()

    /**
     * 查询UP空间动态
     */
    suspend fun page(options: DynamicPageRequest): DynamicPage = parsePage(
        request.read(
            "/x/polymer/web-dynamic/v1/feed/space",
            parameters("host_mid" to options.uid, "offset" to options.offset) + features,
            signed = true, device = true
        )
    )

    /**
     * 查询当前登录账号的动态首页
     */
    suspend fun feed(options: DynamicFeedRequest = DynamicFeedRequest()): DynamicPage = parsePage(
        request.read(
            "/x/polymer/web-dynamic/v1/feed/all", parameters(
                "host_mid" to options.uid, "offset" to options.offset,
                "update_baseline" to options.updateBaseline
            ) + features, signed = true, authenticated = true
        )
    )

    /**
     * 检查更新基线之后的新动态数量
     */
    suspend fun updates(baseline: String): Int {
        require(baseline.matches(Regex("[0-9]+")))
        return request.read(
            "/x/polymer/web-dynamic/v1/feed/all/update", parameters("update_baseline" to baseline),
            authenticated = true
        ).requiredInt("update_num")
    }

    /**
     * 查询单条动态,转发的原动态保留在original中
     */
    suspend fun detail(id: String): BiliDynamic {
        requireId(id)
        return DynamicParser.parse(
            request.read(
                "/x/polymer/web-dynamic/v1/detail", parameters("id" to id) + features,
                signed = true
            ).path("item")
        )
    }

    /**
     * 查询转发列表
     *
     * @param offset 上一页的游标
     */
    suspend fun reposts(id: String, offset: String? = null): DynamicRepostPage {
        requireId(id)
        val data = repostsGuard.query {
            request.read(
                "/x/polymer/web-dynamic/v1/detail/forward",
                parameters("id" to id, "offset" to offset?.takeIf { it.isNotBlank() }),
                signed = true, device = true
            )
        }
        return DynamicParser.reposts(data)
    }

    /**
     * 点赞或取消点赞,不使用语义不确定的切换状态
     */
    suspend fun like(id: String, liked: Boolean = true) {
        requireId(id)
        request.writeJson("/x/dynamic/feed/dyn/thumb", mapOf("dyn_id_str" to id, "up" to if (liked) 1 else 2))
    }

    /**
     * 上传动态图片,支持JPEG、PNG和GIF
     */
    suspend fun uploadImage(file: Path): DynamicImage {
        val bytes = withContext(Dispatchers.IO) {
            require(Files.isRegularFile(file)) { "图片文件无效" }
            Files.newInputStream(file).use { it.readNBytes(IMAGE_LIMIT + 1) }
        }
        return uploadImage(bytes)
    }

    suspend fun uploadImage(bytes: ByteArray): DynamicImage {
        val file = dynamicImageFile(bytes)
        val data = request.execute(
            BiliEndpoint(
                "/x/dynamic/feed/draw/upload_bfs", method = BiliMethod.POST, authentication = BiliAuthentication.CSRF,
                bodyFormat = BiliBodyFormat.MULTIPART, decode = { it }
            ), form = mapOf("category" to "daily", "biz" to "new_dyn"), body = file
        )
        return decodeResponse(data)
    }

    /**
     * 创建投票,将返回的投票组件加入动态正文后才会发布动态
     */
    suspend fun createVote(options: DynamicVoteRequest): DynamicSegment.Vote {
        val data = request.execute(
            BiliEndpoint(
                "/vote_svr/v1/vote_svr/create_vote", BiliService.DYNAMIC, BiliMethod.POST, BiliAuthentication.CSRF,
                bodyFormat = BiliBodyFormat.MULTIPART, decode = { it }
            ), form = options.fields()
        )
        return DynamicSegment.Vote(options.title, data.requiredText("vote_id"))
    }

    suspend fun delete(id: String) {
        requireId(id)
        request.writeJson("/x/dynamic/feed/operate/remove", mapOf("dyn_id_str" to id))
    }

    suspend fun pin(id: String, pinned: Boolean = true) {
        requireId(id)
        val action = if (pinned) "set_top" else "rm_top"
        request.execute(
            BiliEndpoint(
                "/x/dynamic/feed/space/$action", method = BiliMethod.POST, authentication = BiliAuthentication.CSRF,
                bodyFormat = BiliBodyFormat.JSON, device = true, decode = {}
            ), body = mapOf("dyn_str" to id)
        )
    }

    suspend fun repost(id: String, text: String = "转发动态") {
        requireId(id)
        require(text.isNotBlank())
        request.write(
            "/dynamic_repost/v1/dynamic_repost/repost",
            parameters("dynamic_id" to id, "content" to text, "extension" to """{"emoji_type":1}"""),
            BiliService.DYNAMIC
        )
    }

    suspend fun vote(id: String): VoteDetail {
        requireId(id)
        val data = request.read("/vote_svr/v1/vote_svr/vote_info", parameters("vote_id" to id), service = BiliService.DYNAMIC)
        val info = data.path("info")
        val choices = info.path("options")
        if (!choices.isArray) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val items = choices.asIterable().map {
            VoteChoice(it.requiredText("idx"), it.requiredText("desc"), it.path("cnt").asLong(0))
        }
        return VoteDetail(
            id, info.requiredText("title"), info.path("desc").asString(""), items,
            info.path("choice_cnt").asInt(1), info.path("cnt").asLong(0), info.path("endtime").asLong(0).takeIf { it > 0 }
        )
    }

    /**
     * 提交定时动态,定时草稿编号与发布后的动态编号分别处理
     */
    suspend fun schedule(post: DynamicPost, publishAt: Instant): String? {
        require(publishAt.epochSecond > Instant.now().epochSecond)
        val data = request.writeJson("/x/dynamic/feed/create/dyn", post.body(publishAt))
        checkPublished(data)
        return data.path("draft_id").asString("").takeIf { it.isNotBlank() && it != "0" }
    }

    /**
     * 查询尚未发布的定时动态,服务端未在创建时返回编号时可从这里核对
     */
    suspend fun scheduled(): List<ScheduledDynamic> {
        val data = request.read(
            "/dynamic_draft/v1/dynamic_draft/get_drafts", authenticated = true, service = BiliService.DYNAMIC
        )
        val drafts = data.path("drafts")
        if (drafts.isNull || data.isNull) return emptyList()
        return decodeResponse(drafts)
    }

    suspend fun cancelScheduled(draftId: String) = changeScheduled("rm_draft", draftId)

    suspend fun publishNow(draftId: String) = changeScheduled("publish_now", draftId)

    private suspend fun changeScheduled(action: String, draftId: String) {
        requireId(draftId)
        request.write("/dynamic_draft/v1/dynamic_draft/$action", parameters("draft_id" to draftId), BiliService.DYNAMIC)
    }

    /**
     * 发布纯文本动态
     */
    suspend fun publish(text: String): PublishedDynamic = publish(DynamicPost(listOf(DynamicSegment.Text(text))))

    /**
     * 发布图文动态,保留正文中提及和投票的位置
     */
    suspend fun publish(post: DynamicPost): PublishedDynamic {
        val data = request.writeJson("/x/dynamic/feed/create/dyn", post.body())
        checkPublished(data)
        val id = data.path("dyn_id_str").asString("").ifBlank { data.requiredText("dyn_id") }
        if (!id.matches(Regex("[1-9][0-9]{0,19}"))) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return PublishedDynamic(id, data.path("dyn_type").takeIf(JsonNode::isIntegralNumber)?.asInt())
    }

    private fun checkPublished(data: JsonNode) {
        if (!data.has("result")) return
        val code = data.requiredInt("result")
        if (code != 0) throw BiliApiException(BiliErrorKind.BUSINESS, code)
    }

    private fun parsePage(data: JsonNode): DynamicPage {
        val items = data.path("items")
        val hasMore = data.path("has_more")
        if ((!items.isArray && !items.isNull) || !hasMore.isBoolean) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val offset = data.path("offset").asString("")
        if (hasMore.asBoolean() && offset.isBlank()) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return DynamicPage(
            items.toList().map { DynamicParser.parse(it) }, offset, hasMore.asBoolean(),
            data.path("update_baseline").asString("").ifBlank { null })
    }

    private val features = mapOf("platform" to "web", "features" to "itemOpusStyle,opusBigCover")
}
