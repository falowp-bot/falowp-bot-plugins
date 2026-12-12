package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentTarget
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 视频详情,包含分P列表和统计信息
 */
data class BiliVideoInfo(
    val bvid: String,
    val aid: String,
    val cid: String,
    val title: String,
    @field:JsonProperty("desc") val description: String = "",
    @field:JsonProperty("pic") val cover: String = "",
    val duration: Long = 0,
    val pubdate: Long = 0,
    val owner: BiliVideoOwner,
    val pages: List<VideoPage> = emptyList(),
    val stat: VideoStatistics = VideoStatistics(),
) {
    @Suppress("unused")
    val commentTarget: CommentTarget get() = CommentTarget.video(aid)
}

/**
 * 视频作者
 */
data class BiliVideoOwner(val mid: String, val name: String = "", val face: String = "")

/**
 * 视频分P
 */
data class VideoPage(val cid: String, val page: Int, val part: String, val duration: Long = 0)

/**
 * 视频统计
 */
data class VideoStatistics(
    val view: Long = 0,
    val like: Long = 0,
    val coin: Long = 0,
    val favorite: Long = 0,
    val reply: Long = 0
)

/**
 * AI摘要结果,无摘要时保留明确的空结果
 */
data class BiliVideoAiSummary(
    @field:JsonProperty("model_result") val modelResult: BiliVideoAiSummaryInfo = BiliVideoAiSummaryInfo(),
    val code: Int = 0,
    val stid: String = "",
) {
    val state: SummaryState
        get() = when (code) {
            0 -> if (support()) SummaryState.AVAILABLE else SummaryState.UNAVAILABLE
            1 -> if (stid == "0") SummaryState.PENDING else SummaryState.NO_SPEECH
            else -> SummaryState.UNAVAILABLE
        }

    fun support(): Boolean = code == 0 && (modelResult.summary.isNotBlank() || modelResult.outline.isNotEmpty())
}

/**
 * 摘要生成状态
 */
enum class SummaryState {
    AVAILABLE, PENDING, NO_SPEECH, UNAVAILABLE
}

/**
 * AI摘要正文和章节
 */
data class BiliVideoAiSummaryInfo(
    @field:JsonProperty("result_type") val resultType: Int = 0,
    val summary: String = "",
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val outline: List<BiliVideoAiSummaryOutline> = emptyList(),
)

/**
 * 摘要章节
 */
data class BiliVideoAiSummaryOutline(
    val title: String,
    @field:JsonProperty("part_outline") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val part: List<BiliVideoAiSummaryOutlinePart> = emptyList(),
    val timestamp: Long = 0
)

/**
 * 章节时间点与正文
 */
data class BiliVideoAiSummaryOutlinePart(val timestamp: Long, val content: String)
