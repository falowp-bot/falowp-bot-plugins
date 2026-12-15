package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.search.*
import com.blr19c.falowp.bot.plugins.bili.api.video.*

/**
 * 用户空间、搜索和视频。登录账号的互动记录及播放地址仅对超级管理员开放
 */
internal fun BiliCapabilities.content(client: BiliClient) {
    val user = client.user
    read("user.profile", "用户资料", user::profile)
    read("user.statistics", "用户统计", user::statistics)
    read("user.notice", "空间公告", user::notice)
    read("user.pinnedVideo", "置顶视频", user::pinnedVideo)
    read("user.masterpieces", "用户代表作", user::masterpieces)
    read("user.videos", "用户投稿", user::videos, allowAdminSession = true)
    write("user.updateNotice", "修改空间公告", user::updateNotice)
    write("user.pinVideo", "置顶空间视频", user::pinVideo)
    write("user.unpinVideo", "取消视频置顶", user::unpinVideo)
    write("user.masterpiece", "设置或取消代表作", user::masterpiece)

    val search = client.search
    read("search.all", "综合搜索", SearchQueries(search)::all)
    read("search.defaultKeyword", "默认搜索词", search::defaultKeyword)
    read("search.trending", "热搜榜", search::trending)
    read("search.suggest", "搜索建议", search::suggest)
    read("search.videos", "搜索视频", search::videos)
    read("search.users", "搜索用户", search::users)
    read("search.liveRooms", "搜索直播间", search::liveRooms)

    val video = client.video
    val queries = VideoQueries(video)
    read("video.resolveBvid", "从分享内容解析BV号", video::resolveBvid)
    read("video.shortUrl", "视频短链接", video::shortUrl)
    read("video.detail", "视频详情", queries::detail)
    read("video.pages", "视频分P列表", video::pages)
    read("video.description", "视频简介", video::description)
    read("video.related", "相关推荐", video::related)
    account("video.tags", "视频标签", video::tags)
    read("video.popular", "热门视频", video::popular)
    read("video.ranking", "分区排行榜", video::ranking)
    read("video.snapshots", "视频预览图", video::snapshots)
    account("video.summary", "视频摘要", queries::summary, "需登录B站账号")
    read("video.subtitle", "读取指定语言字幕", queries::subtitle)
    account("video.player", "播放器信息和字幕轨道", video::player)
    account("video.playUrl", "视频播放地址", queries::playUrl)
    account("video.recentlyLiked", "查询视频点赞状态", video::recentlyLiked)
    account("video.coins", "查询视频投币数", video::coins)
    write("video.like", "点赞或取消点赞", video::like)
    write("video.addCoins", "为视频投币", video::addCoins)
    read("danmaku.list", "视频弹幕", video.danmaku::list)
    read("danmaku.trend", "弹幕趋势", video::danmakuTrend)
    write("danmaku.send", "发送视频弹幕", video.danmaku::send)
    write("danmaku.recall", "撤回视频弹幕", video.danmaku::recall)
    write("danmaku.interaction", "发布或修改作者互动弹幕", video.danmaku::interaction)
}

/**
 * 为重载方法选定唯一入口,字幕地址只从播放器查询
 */
internal class VideoQueries(private val api: VideoApi) {
    suspend fun detail(video: VideoId) = api.detail(video)
    suspend fun summary(video: VideoId, cid: String? = null) = api.summary(video, cid)
    suspend fun subtitle(video: VideoId, cid: String, language: String) = api.subtitle(api.player(video, cid), language)

    suspend fun playUrl(
        video: VideoId, cid: String, quality: Int = 80, format: VideoStreamFormat = VideoStreamFormat.DASH,
        allow4k: Boolean = false
    ) = api.playUrl(VideoPlayRequest(video, cid, quality, format, allow4k))
}

/**
 * 仅返回已建模的搜索分组,避免重复返回网页原始响应
 */
internal class SearchQueries(private val api: SearchApi) {
    suspend fun all(keyword: String, page: Int = 1): SearchResults {
        (val videos, val users, val liveRooms, val counts, val current = page, val totalPages) = api.all(keyword, page)
        return SearchResults(videos, users, liveRooms, counts, current, totalPages)
    }
}

internal data class SearchResults(
    val videos: List<SearchVideo>, val users: List<SearchUser>, val liveRooms: List<SearchLiveRoom>,
    val counts: Map<String, Long>, val page: Int, val totalPages: Int?
)
