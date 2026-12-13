package com.blr19c.falowp.bot.plugins.bili.api.submission.season

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 本人创建的视频合集
 */
data class VideoSeason(
    val id: Long,
    val title: String,
    val cover: String,
    @field:JsonProperty("desc") val description: String = "",
    @field:JsonProperty("isEnd") val ended: Int = 0,
    val state: Int = 0,
    val rejectReason: String = "",
    @field:JsonProperty("is_pay") val paid: Int = 0,
    @field:JsonProperty("ep_num") val episodeCount: Int = 0,
)

/**
 * 合集列表项,预览视频仅包含服务端返回的部分单集
 */
data class SeasonEntry(
    val season: VideoSeason,
    val sections: List<SeasonSection>,
    val preview: List<SeasonEpisode>,
    val statistics: SeasonStatistics?,
)

data class SeasonStatistics(
    val view: Long = 0,
    val danmaku: Long = 0,
    val reply: Long = 0,
    val fav: Long = 0,
    val coin: Long = 0,
    val share: Long = 0,
    val like: Long = 0,
    val subscription: Long = 0,
)

/**
 * 合集小节
 */
data class SeasonSection(
    val id: Long,
    val seasonId: Long,
    val title: String,
    val order: Int = 0,
    val type: Int = 1,
    @field:JsonProperty("epCount") val episodeCount: Int = 0,
)

data class SeasonSectionDetail(val section: SeasonSection, val episodes: List<SeasonEpisode>)

/**
 * 合集内单集,id用于排序,aid和cid分别标识稿件和分P
 */
data class SeasonEpisode(
    val id: Long,
    val title: String,
    val aid: String,
    val bvid: String,
    val cid: String,
    val order: Int,
    val state: Int = 0,
    val cover: String = "",
)

/**
 * 将已投稿的视频加入小节
 */
data class AddEpisode(val aid: String, val cid: String, val title: String) {
    init {
        require((aid.toLongOrNull() ?: 0) > 0 && (cid.toLongOrNull() ?: 0) > 0 && title.isNotBlank())
    }
}

@Suppress("unused")
enum class SeasonOrder(val field: String) { CREATED("ctime"), MODIFIED("mtime") }
