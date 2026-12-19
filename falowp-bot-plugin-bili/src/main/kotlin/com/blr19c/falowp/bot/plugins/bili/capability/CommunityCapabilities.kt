package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentTarget
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.*
import com.blr19c.falowp.bot.plugins.bili.api.live.LiveManagementApi
import java.time.Instant
import java.util.Base64

/**
 * 动态、评论和直播,不返回登录凭证、弹幕连接令牌和推流密钥
 */
internal fun BiliCapabilities.community(client: BiliClient) {
    account("auth.status", "登录状态", client.auth::status)
    write("auth.refresh", "按需刷新登录会话", client.auth::refreshIfNeeded)

    val dynamic = client.dynamic
    val posts = DynamicOperations(dynamic)
    read("dynamic.page", "UP主空间动态", posts::page)
    read("dynamic.detail", "动态详情", posts::detail)
    read("dynamic.reposts", "动态转发列表", dynamic::reposts, allowAdminSession = true)
    read("dynamic.vote", "投票详情", dynamic::vote)
    account("dynamic.feed", "登录账号动态首页", posts::feed)
    account("dynamic.updates", "动态更新数量", dynamic::updates)
    account("dynamic.scheduled", "定时动态列表", dynamic::scheduled)
    write("dynamic.like", "点赞或取消点赞动态", dynamic::like)
    write("dynamic.pin", "置顶或取消置顶动态", dynamic::pin)
    write("dynamic.delete", "删除动态", dynamic::delete)
    write("dynamic.repost", "转发动态", dynamic::repost)
    write("dynamic.uploadImage", "上传动态或评论配图", posts::uploadImage, "传入标准 Base64 编码的 JPEG、PNG 或 GIF")
    write("dynamic.createVote", "创建动态投票", dynamic::createVote)
    write("dynamic.publish", "发布图文动态", posts::publish, "正文按顺序传入文本片段，可为片段指定 uid 或 voteId")
    write("dynamic.schedule", "定时发布动态", posts::schedule)
    write("dynamic.cancelScheduled", "取消定时动态", dynamic::cancelScheduled)
    write("dynamic.publishNow", "立即发布定时动态", dynamic::publishNow)

    val comment = client.comment
    read("comment.page", "主评论列表", comment::page, "target.oid 使用数字标识，type 默认 1 表示视频")
    read("comment.replies", "评论回复列表", comment::replies)
    read("comment.detail", "根评论详情", comment::detail)
    read("comment.count", "评论总数", comment::count)
    account("comment.search", "搜索本人收到的评论", comment::search)
    write("comment.add", "发布或回复评论", comment::add)
    write("comment.delete", "删除评论", comment::delete)
    write("comment.like", "点赞或取消点赞评论", comment::like)
    write("comment.dislike", "点踩或取消点踩评论", comment::dislike)
    write("comment.pin", "置顶或取消置顶评论", comment::pin)

    val live = client.live
    val manage = live.manage
    read("live.room", "直播间详情", live::room)
    read("live.announcement", "直播间公告", live::announcement)
    read("live.initializeRoom", "解析直播间短号", live::initializeRoom)
    read("live.rooms", "查询主播开播状态", live::rooms)
    read("live.areas", "直播分区", manage::areas)
    account("live.playUrl", "直播播放地址", live::playUrl)
    account("live.muted", "直播禁言记录", manage::muted)
    write("live.sendMessage", "发送直播弹幕", live::sendMessage)
    write("live.update", "修改直播间标题或分区", manage::update)
    write("live.updateAnnouncement", "修改直播间公告", manage::updateAnnouncement)
    write("live.start", "开播", LiveOperations(manage)::start, "只返回开播状态，不启动推流")
    write("live.stop", "下播", manage::stop)
    write("live.mute", "禁言直播间用户", manage::mute, "时长按小时计算，0 表示本场直播，-1 表示永久")
    write("live.unmute", "解除直播间禁言", manage::unmute)
}

internal class LiveOperations(private val api: LiveManagementApi) {
    suspend fun start(roomId: String, areaId: Int): LiveStatus {
        (val status, val changed) = api.start(roomId, areaId)
        return LiveStatus(status, changed)
    }
}

internal data class LiveStatus(val status: String, val changed: Boolean)

internal data class PostSegment(val text: String, val uid: String? = null, val voteId: String? = null) {
    fun segment(): DynamicSegment {
        require(uid == null || voteId == null) { "同一片段不能同时指定用户和投票" }
        return when {
            uid != null -> DynamicSegment.Mention(text, uid)
            voteId != null -> DynamicSegment.Vote(text, voteId)
            else -> DynamicSegment.Text(text)
        }
    }
}

internal data class PostContent(
    val contents: List<PostSegment> = emptyList(), val images: List<DynamicImage> = emptyList(),
    val topic: DynamicTopic? = null, val comments: DynamicComments = DynamicComments.OPEN
) {
    fun post() = DynamicPost(contents.map { it.segment() }, images, topic, comments)
}

internal class DynamicOperations(private val api: DynamicApi) {
    suspend fun page(options: DynamicPageRequest) = api.page(options).view()
    suspend fun feed(options: DynamicFeedRequest) = api.feed(options).view()
    suspend fun detail(id: String) = api.detail(id).view()
    suspend fun publish(options: PostContent) = api.publish(options.post())
    suspend fun schedule(post: PostContent, publishAt: Instant) = api.schedule(post.post(), publishAt)
    suspend fun uploadImage(base64: String) = api.uploadImage(imageBytes(base64, IMAGE_LIMIT))
}

internal fun imageBytes(base64: String, limit: Int): ByteArray {
    require(base64.length in 1..((limit + 2) / 3 * 4)) { "图片过大或为空" }
    return Base64.getDecoder().decode(base64)
}

/**
 * 动态原文可能包含账号相关字段,工具只返回已解析的内容和转发链
 */
internal data class DynamicView(
    val id: String, val type: String, val author: DynamicAuthor?, val content: DynamicContent,
    val publishedAt: Long, val url: String, val statistics: DynamicStatistics, val original: DynamicView?,
    val pinned: Boolean, val commentTarget: CommentTarget?
)

internal data class DynamicResults(
    val items: List<DynamicView>, val offset: String, val hasMore: Boolean, val updateBaseline: String?
)

private fun BiliDynamic.view(): DynamicView {
    val safe = if (content is DynamicContent.Unknown) DynamicContent.Text(content.text) else content
    return DynamicView(id, type, author, safe, publishedAt, url, statistics, original?.view(), pinned, commentTarget)
}

private fun DynamicPage.view() = DynamicResults(items.map { it.view() }, offset, hasMore, updateBaseline)
