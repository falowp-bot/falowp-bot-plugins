package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.api.dynamic.BiliDynamic
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicContent
import com.blr19c.falowp.bot.plugins.bili.api.live.BiliRoomInfo
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoAiSummary
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoInfo
import com.blr19c.falowp.bot.system.TextTemplates
import com.fasterxml.jackson.annotation.JsonValue

internal val cardText = TextTemplates("bot.plugin.bili.card")

/**
 * 已入库的标签保持稳定，展示名称在渲染时读取
 */
internal enum class BiliCardLabel(
    @get:JsonValue @Suppress("unused") val storedLabel: String,
    val captionKey: String
) {
    DYNAMIC("动态更新", "dynamic"),
    LIVE_START("正在直播", "liveStart"),
    LIVE_END("直播结束", "liveEnd"),
    SUMMARY("视频摘要", "summary");

    val text: String get() = cardText(captionKey)
}

/**
 * 统一消息卡片数据,同时支持图片和文字展示
 */
internal data class BiliCard(
    val label: BiliCardLabel,
    val author: String,
    val title: String,
    val body: String,
    val url: String,
    val timestamp: Long = System.currentTimeMillis() / 1000,
    val details: List<String> = emptyList(),
    val pictures: List<String> = emptyList(),
    val avatar: String = "",
    val duration: Long = 0,
    val chapters: List<BiliChapter> = emptyList()
) {
    fun chapterText(): String = chapters.joinToString("\n") { (val time, val title) -> "$time  $title" }

    fun text(): String = listOf(
        cardText("header", "label" to label.text, "author" to author),
        title, body, details.joinToString("\n"), chapterText(), url
    ).filter { it.isNotBlank() }.joinToString("\n")
}

/**
 * 章节时间和标题分列排版，纯文本消息才合并成行
 */
internal data class BiliChapter(val time: String, val title: String)

/**
 * 将API模型转换为插件展示数据
 */
internal object BiliCards {
    fun dynamic(item: BiliDynamic): BiliCard {
        val content = item.content
        val title = when (content) {
            is DynamicContent.Video -> content.video.title
            is DynamicContent.Article -> content.title.ifBlank { cardText("article") }
            is DynamicContent.Gallery -> cardText("gallery", "count" to content.pictures.size)
            is DynamicContent.Live -> content.title
            else -> cardText(if (item.original != null) "repost" else "posted")
        }
        val pictures = pictures(content).ifEmpty { item.original?.let { pictures(it.content) }.orEmpty() }
        val original = item.original?.let { (val author, val originalContent = content) ->
            cardText(
                "original", "author" to (author?.name ?: cardText("originalAuthor")),
                "content" to text(originalContent).take(240)
            )
        }
        return BiliCard(
            BiliCardLabel.DYNAMIC, item.author?.name.orEmpty(), title, text(content).take(1800), item.url,
            item.publishedAt.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000),
            details = listOfNotNull(original),
            pictures = pictures.distinct().take(3),
            avatar = item.author?.avatar.orEmpty()
        )
    }

    private fun pictures(content: DynamicContent): List<String> = when (content) {
        is DynamicContent.Video -> listOf(content.video.cover)
        is DynamicContent.Gallery -> content.pictures.map { it.url }
        is DynamicContent.Article -> content.pictures.map { it.url }
        is DynamicContent.Live -> listOf(content.cover)
        else -> emptyList()
    }.filter(String::isNotBlank)

    private fun text(content: DynamicContent): String = when (content) {
        is DynamicContent.Text -> content.text
        is DynamicContent.Gallery -> content.text
        is DynamicContent.Video -> content.text.ifBlank { content.video.description.ifBlank { content.video.title } }
        is DynamicContent.Article -> content.text
        is DynamicContent.Live -> content.text
        is DynamicContent.Unavailable -> content.reason
        is DynamicContent.Unknown -> content.text.ifBlank { cardText("unknownContent") }
    }

    fun live(room: BiliRoomInfo, started: Boolean): BiliCard = BiliCard(
        if (started) BiliCardLabel.LIVE_START else BiliCardLabel.LIVE_END,
        room.name,
        room.title,
        cardText(if (started) "started" else "ended"),
        "https://live.bilibili.com/${room.roomId}",
        details = listOf(cardText("room", "roomId" to room.roomId)),
        pictures = listOf(room.cover),
        avatar = room.face
    )

    fun summary(video: BiliVideoInfo, summary: BiliVideoAiSummary): BiliCard = BiliCard(
        BiliCardLabel.SUMMARY, video.owner.name,
        video.title, summary.modelResult.summary.take(1800), "https://www.bilibili.com/video/${video.bvid}",
        timestamp = video.pubdate.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000),
        pictures = listOf(video.cover),
        avatar = video.owner.face,
        duration = video.duration,
        chapters = summary.modelResult.outline.take(8)
            .map { (val title, val timestamp) ->
                BiliChapter(formatDuration(timestamp), title)
            }
    )
}

/**
 * 视频时长和章节时间点使用同一时间格式
 */
internal fun formatDuration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    val prefix = if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}" else minutes.toString()
    return "$prefix:${(seconds % 60).toString().padStart(2, '0')}"
}
