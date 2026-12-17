package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.api.dynamic.BiliDynamic
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicContent
import com.blr19c.falowp.bot.plugins.bili.api.live.BiliRoomInfo
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoAiSummary
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoInfo
import com.fasterxml.jackson.annotation.JsonValue

/**
 * 待投递记录沿用原有的标签文本，随图文案按卡片类型单独配置
 */
internal enum class BiliCardLabel(@get:JsonValue val text: String, val captionKey: String) {
    DYNAMIC("动态更新", "dynamic"),
    LIVE_START("正在直播", "liveStart"),
    LIVE_END("直播结束", "liveEnd"),
    SUMMARY("视频摘要", "summary")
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

    fun text(): String = listOf("【${label.text}】$author", title, body, details.joinToString("\n"), chapterText(), url)
        .filter { it.isNotBlank() }.joinToString("\n")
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
            is DynamicContent.Article -> content.title.ifBlank { "分享了一条图文动态" }
            is DynamicContent.Gallery -> "分享了 ${content.pictures.size} 张图片"
            is DynamicContent.Live -> content.title
            else -> if (item.original != null) "转发了一条动态" else "发布了一条新动态"
        }
        val pictures = pictures(content).ifEmpty { item.original?.let { pictures(it.content) }.orEmpty() }
        val original = item.original?.let { (val author, val originalContent = content) ->
            "@${author?.name ?: "原作者"}  ${text(originalContent).take(240)}"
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
        is DynamicContent.Unknown -> content.text.ifBlank { "打开B站查看完整内容" }
    }

    fun live(room: BiliRoomInfo, started: Boolean): BiliCard = BiliCard(
        if (started) BiliCardLabel.LIVE_START else BiliCardLabel.LIVE_END,
        room.name,
        room.title,
        if (started) "直播已开始，点击链接进入直播间" else "本场直播已结束，下次再见",
        "https://live.bilibili.com/${room.roomId}",
        details = listOf("直播间 ${room.roomId}"),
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
