package com.blr19c.falowp.bot.plugins.bili.api.submission.analytics

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 创作中心可查询的增量指标
 */
@Suppress("unused")
enum class VideoMetric(val code: Int) {
    PLAY(1), DANMAKU(2), COMMENT(3), SHARE(4), COIN(5), FAVORITE(6), CHARGE(7), LIKE(8)
}

/**
 * 缺失指标保留为空,避免误认为零增长
 */
data class CreatorOverview(
    @field:JsonProperty("total_click") val views: Long,
    @field:JsonProperty("total_fans") val fans: Long,
    @field:JsonProperty("total_coin") val coins: Long? = null,
    @field:JsonProperty("total_elec") val charges: Long? = null,
    @field:JsonProperty("total_fav") val favorites: Long? = null,
    @field:JsonProperty("total_like") val likes: Long? = null,
    @field:JsonProperty("total_share") val shares: Long? = null,
    @field:JsonProperty("total_dm") val danmaku: Long? = null,
    @field:JsonProperty("total_reply") val comments: Long? = null,
    @field:JsonProperty("incr_click") val newViews: Long? = null,
    @field:JsonProperty("incr_fans") val newFans: Long? = null,
    @field:JsonProperty("inc_coin") val newCoins: Long? = null,
    @field:JsonProperty("inc_elec") val newCharges: Long? = null,
    @field:JsonProperty("inc_fav") val newFavorites: Long? = null,
    @field:JsonProperty("inc_like") val newLikes: Long? = null,
    @field:JsonProperty("inc_share") val newShares: Long? = null,
    @field:JsonProperty("incr_dm") val newDanmaku: Long? = null,
    @field:JsonProperty("incr_reply") val newComments: Long? = null,
)

/**
 * 单个稿件的播放、互动和转化指标
 */
data class VideoPerformance(
    val aid: String,
    val bvid: String,
    val title: String,
    val play: Long,
    val cover: String = "",
    val pubtime: Long? = null,
    val duration: Long? = null,
    val like: Long? = null,
    val comment: Long? = null,
    val dm: Long? = null,
    val fav: Long? = null,
    val coin: Long? = null,
    val share: Long? = null,
    @field:JsonProperty("full_play_ratio") val completionRate: Double? = null,
    @field:JsonProperty("crash_rate") val earlyExitRate: Double? = null,
    @field:JsonProperty("interact_rate") val interactionRate: Double? = null,
    @field:JsonProperty("avg_play_time") val averagePlayTime: Double? = null,
    @field:JsonProperty("total_new_attention_cnt") val newFans: Long? = null,
    @field:JsonProperty("play_trans_fan_rate") val fanConversionRate: Double? = null,
)

data class DailyGrowth(
    @field:JsonProperty("date_key") val timestamp: Long,
    @field:JsonProperty("total_inc") val growth: Long,
)

data class VideoSurvey(
    @field:JsonProperty("total_inc") val total: Long,
    @field:JsonProperty("arc_inc") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val videos: List<VideoGrowth> = emptyList(),
    @field:JsonProperty("type_rank") val rankings: Map<String, Long>? = null,
)

data class VideoGrowth(val aid: String, val bvid: String, val title: String, val incr: Long, val daytime: Long)

/**
 * 来源名称由平台返回,包含搜索、推荐、空间等页面和各播放终端
 */
data class PlaybackSources(
    @field:JsonProperty("page_source") val pages: Map<String, Double>,
    @field:JsonProperty("play_proportion") val platforms: Map<String, Double>,
)

data class AudienceDistribution(
    @field:JsonProperty("viewer_area") val regions: AudienceGroups,
    @field:JsonProperty("viewer_base") val viewers: AudienceGroups,
    val period: Map<String, String>? = null,
)

data class AudienceGroups(
    val fan: Map<String, Long>,
    @field:JsonProperty("not_fan") val nonFan: Map<String, Long>,
)
