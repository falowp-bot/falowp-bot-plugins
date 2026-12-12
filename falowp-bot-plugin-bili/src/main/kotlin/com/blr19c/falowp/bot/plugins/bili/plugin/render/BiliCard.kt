package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.api.dynamic.BiliDynamic
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicContent
import com.blr19c.falowp.bot.plugins.bili.api.live.BiliRoomInfo
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoAiSummary
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoInfo

/**
 * 统一消息卡片数据,同时支持图片和文字展示
 */
internal data class BiliCard(
    val label: String,
    val author: String,
    val title: String,
    val body: String,
    val url: String,
    val timestamp: Long = System.currentTimeMillis() / 1000,
    val details: List<String> = emptyList(),
    val pictures: List<String> = emptyList()
) {
    fun text(): String = listOf("【$label】$author", title, body, details.joinToString("\n"), url)
        .filter { it.isNotBlank() }.joinToString("\n")
}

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
        val pictures = when (content) {
            is DynamicContent.Video -> listOf(content.video.cover)
            is DynamicContent.Gallery -> content.pictures.map { it.url }
            is DynamicContent.Article -> content.pictures.map { it.url }
            is DynamicContent.Live -> listOf(content.cover)
            else -> emptyList()
        }
        val original = item.original?.let { (val author, val originalContent = content) ->
            "@${author?.name ?: "原作者"}  ${text(originalContent).take(240)}"
        }
        return BiliCard(
            "动态更新", item.author?.name.orEmpty(), title, text(content).take(1800), item.url,
            item.publishedAt.takeIf { it > 0 } ?: (System.currentTimeMillis() / 1000),
            listOfNotNull(original), pictures.take(3)
        )
    }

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
        if (started) "正在直播" else "直播结束",
        room.name,
        room.title,
        if (started) "直播已开始,点击链接进入直播间" else "本场直播已结束,下次再见",
        "https://live.bilibili.com/${room.roomId}",
        details = listOf("直播间 ${room.roomId}"),
        pictures = listOf(room.cover)
    )

    fun summary(video: BiliVideoInfo, summary: BiliVideoAiSummary): BiliCard = BiliCard(
        "视频摘要", video.owner.name,
        video.title, summary.modelResult.summary.take(1800), "https://www.bilibili.com/video/${video.bvid}",
        pictures = listOf(video.cover),
        details = summary.modelResult.outline.take(8)
            .map { (val title, val timestamp) ->
                val seconds = (timestamp % 60).toString().padStart(2, '0')
                "${timestamp / 60}:$seconds  $title"
            }
    )
}
