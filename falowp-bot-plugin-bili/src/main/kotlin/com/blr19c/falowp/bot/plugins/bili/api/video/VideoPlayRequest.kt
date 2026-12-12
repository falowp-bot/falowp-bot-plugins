package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId

/**
 * 播放流格式,DASH可返回独立的视频和音频轨道
 */
@Suppress("unused")
enum class VideoStreamFormat(val value: Int) { MP4(1), DASH(16), DASH_ALL(4048) }

/**
 * 单个分P的播放请求,quality为B站画质代码
 */
data class VideoPlayRequest(
    val video: VideoId, val cid: String, val quality: Int = 80,
    val format: VideoStreamFormat = VideoStreamFormat.DASH, val allow4k: Boolean = false
) {
    init {
        requireId(cid)
        require(quality > 0)
    }
}
