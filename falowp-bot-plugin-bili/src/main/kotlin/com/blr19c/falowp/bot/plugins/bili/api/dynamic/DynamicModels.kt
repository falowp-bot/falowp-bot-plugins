package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentTarget
import tools.jackson.databind.JsonNode

/**
 * 动态分页结果,更新基线用于检查首页是否有新动态
 */
data class DynamicPage(
    val items: List<BiliDynamic>,
    val offset: String,
    val hasMore: Boolean,
    val updateBaseline: String? = null
)

/**
 * 动态详情,内容类型与原始类型分开,未知类型不会被当成空文本
 */
data class BiliDynamic(
    val id: String, val type: String, val author: DynamicAuthor?, val content: DynamicContent,
    val publishedAt: Long, val url: String, val statistics: DynamicStatistics,
    val original: BiliDynamic? = null, val pinned: Boolean = false, val raw: JsonNode,
    val commentTarget: CommentTarget? = null
)

/**
 * 动态作者,已删除或不可见动态可能没有作者
 */
data class DynamicAuthor(val uid: String, val name: String, val avatar: String)

/**
 * 动态互动统计
 */
data class DynamicStatistics(
    val likes: Long = 0,
    val comments: Long = 0,
    val reposts: Long = 0,
    val liked: Boolean = false
)

/**
 * 动态内容,保留文本、图片、视频、图文和直播各自的必要信息
 */
sealed interface DynamicContent {
    data class Text(val text: String) : DynamicContent
    data class Gallery(val text: String, val pictures: List<DynamicPicture>) : DynamicContent
    data class Video(val text: String, val video: DynamicVideo) : DynamicContent
    data class Article(val title: String, val text: String, val pictures: List<DynamicPicture>, val url: String) :
        DynamicContent

    data class Live(val text: String, val roomId: String?, val title: String, val cover: String, val url: String) :
        DynamicContent

    data class Unavailable(val reason: String) : DynamicContent
    data class Unknown(val type: String, val text: String, val raw: JsonNode) : DynamicContent
}

/**
 * 动态图片,尺寸不存在时为零
 */
data class DynamicPicture(val url: String, val width: Int = 0, val height: Int = 0)

/**
 * 动态内的视频卡片
 */
data class DynamicVideo(
    val aid: String?,
    val bvid: String?,
    val title: String,
    val description: String,
    val cover: String,
    val url: String
)

/**
 * 转发分页
 */
data class DynamicRepostPage(
    val items: List<DynamicRepost>,
    val hasMore: Boolean,
    val offset: String?,
    val total: Int
)

/**
 * 转发动态
 *
 * @param publishedAt 发布时间戳，平台只提供展示时间时为0
 * @param publishTime 平台返回的展示时间
 */
data class DynamicRepost(
    val id: String, val author: DynamicAuthor, val text: String, val publishedAt: Long, val publishTime: String = ""
)
