package com.blr19c.falowp.bot.plugins.bili.api.video

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 播放器元数据,没有字幕或章节时保留空集合
 */
data class VideoPlayer(
    val aid: String, val bvid: String, val cid: String,
    val subtitle: VideoSubtitles? = null,
    @field:JsonProperty("view_points") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val chapters: List<VideoChapter> = emptyList(),
    @field:JsonProperty("need_login_subtitle") val subtitleRequiresLogin: Boolean = false,
    @field:JsonProperty("last_play_time") val lastPlayMillis: Long = 0
)

/**
 * 字幕轨道列表,地址指向平台字幕文件
 */
data class VideoSubtitles(@field:JsonSetter(nulls = Nulls.AS_EMPTY) val subtitles: List<VideoSubtitle> = emptyList())

/**
 * 字幕轨道
 */
data class VideoSubtitle(
    val id: String, @field:JsonProperty("lan") val language: String,
    @field:JsonProperty("lan_doc") val languageName: String,
    @field:JsonProperty("subtitle_url") val url: String,
    @field:JsonProperty("ai_type") val aiType: Int = 0
)

/**
 * 视频章节,起止时间单位为秒
 */
data class VideoChapter(
    val title: String,
    val from: Long,
    val to: Long,
    val content: String = "",
    @field:JsonProperty("imgUrl") val image: String = ""
)

/**
 * 播放地址,MP4和DASH按返回格式分别读取
 */
data class VideoPlayUrl(
    val quality: Int, val format: String = "", val timelength: Long = 0,
    @field:JsonProperty("accept_quality") val availableQualities: List<Int> = emptyList(),
    @field:JsonProperty("accept_description") val qualityDescriptions: List<String> = emptyList(),
    val dash: VideoDash? = null,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val durl: List<VideoSegment> = emptyList()
)

/**
 * DASH媒体轨道
 */
data class VideoDash(
    val duration: Double = 0.0,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val video: List<VideoTrack> = emptyList(),
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val audio: List<VideoTrack> = emptyList()
)

/**
 * DASH单轨道,保留编码和备用地址
 */
data class VideoTrack(
    val id: Int,
    @param:JsonAlias("base_url", "baseUrl") val url: String,
    @param:JsonAlias(
        "backup_url",
        "backupUrl"
    ) @field:JsonSetter(nulls = Nulls.AS_EMPTY) val backupUrls: List<String> = emptyList(),
    val bandwidth: Long = 0,
    @param:JsonAlias("mime_type", "mimeType") val mimeType: String = "",
    val codecs: String = "", val width: Int = 0, val height: Int = 0,
    @param:JsonAlias("frame_rate", "frameRate") val frameRate: String = "", val codecid: Int = 0
)

/**
 * MP4媒体地址
 */
data class VideoSegment(
    val order: Int, val length: Long, val size: Long, val url: String,
    @field:JsonProperty("backup_url") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val backupUrls: List<String> = emptyList()
)

/**
 * 视频标签
 */
data class VideoTag(
    @field:JsonProperty("tag_id") val id: String? = null,
    @field:JsonProperty("tag_name") val name: String,
    @field:JsonProperty("tag_type") val type: String = "",
    @field:JsonProperty("music_id") val musicId: String? = null,
    @field:JsonProperty("jump_url") val url: String = ""
)

/**
 * 热门列表,服务端no_more表示已到末尾
 */
data class PopularVideos(val list: List<BiliVideoInfo>, @field:JsonProperty("no_more") val noMore: Boolean)

/**
 * 排行榜
 */
data class VideoRanking(val list: List<BiliVideoInfo>, val note: String = "")
