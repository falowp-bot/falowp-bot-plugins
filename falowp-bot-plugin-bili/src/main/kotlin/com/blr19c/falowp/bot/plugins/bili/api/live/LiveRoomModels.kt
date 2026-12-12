package com.blr19c.falowp.bot.plugins.bili.api.live

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 直播间初始化信息,用于短号转真实房间号
 */
data class LiveRoomIdentity(
    @field:JsonProperty("room_id") val roomId: String,
    @field:JsonProperty("short_id") val shortId: String,
    val uid: String,
    @field:JsonProperty("live_status") val liveStatus: Int,
    @field:JsonProperty("is_hidden") val hidden: Boolean = false,
    @field:JsonProperty("is_locked") val locked: Boolean = false,
    val encrypted: Boolean = false
)

/**
 * 房间详情,description为平台返回的HTML文本
 */
data class LiveRoomDetail(
    @field:JsonProperty("room_id") val roomId: String, val uid: String, val title: String,
    @field:JsonProperty("short_id") val shortId: String = "0",
    @field:JsonProperty("live_status") val liveStatus: Int,
    @field:JsonProperty("user_cover") val cover: String = "",
    val description: String = "", val online: Long = 0, val attention: Long = 0,
    @field:JsonProperty("area_id") val areaId: Int = 0,
    @field:JsonProperty("area_name") val areaName: String = "",
    @field:JsonProperty("parent_area_id") val parentAreaId: Int = 0,
    @field:JsonProperty("parent_area_name") val parentAreaName: String = "",
    @field:JsonProperty("live_time") val liveTime: String = ""
)

/**
 * 直播取流请求,接口仅返回地址
 */
data class LivePlayRequest(val roomId: String, val quality: Int = 150, val onlyAudio: Boolean = false) {
    init {
        requireId(roomId)
        require(quality > 0)
    }
}

/**
 * 直播播放信息,未开播时playurlInfo可能为空
 */
data class LivePlayInfo(
    @field:JsonProperty("room_id") val roomId: String,
    @field:JsonProperty("live_status") val liveStatus: Int,
    @field:JsonProperty("playurl_info") val playurlInfo: LivePlayData? = null
)

/**
 * 直播取流数据
 */
data class LivePlayData(val playurl: LivePlayUrl? = null)

/**
 * 直播协议列表
 */
data class LivePlayUrl(@field:JsonSetter(nulls = Nulls.AS_EMPTY) val stream: List<LiveStreamProtocol> = emptyList())

/**
 * HTTP流或HLS协议
 */
data class LiveStreamProtocol(@field:JsonProperty("protocol_name") val name: String, val format: List<LiveStreamFormat>)

/**
 * FLV、TS或FMP4封装
 */
data class LiveStreamFormat(@field:JsonProperty("format_name") val name: String, val codec: List<LiveStreamCodec>)

/**
 * 编码与可选画质,完整地址由host、baseUrl、extra依次拼接
 */
data class LiveStreamCodec(
    @field:JsonProperty("codec_name") val name: String,
    @field:JsonProperty("current_qn") val quality: Int,
    @field:JsonProperty("accept_qn") val availableQualities: List<Int>,
    @field:JsonProperty("base_url") val baseUrl: String,
    @field:JsonProperty("url_info") val servers: List<LiveStreamServer>
) {
    @Suppress("unused")
    fun urls(): List<String> = servers.map { (val host, val extra) -> host + baseUrl + extra }
}

/**
 * 直播CDN地址信息
 */
data class LiveStreamServer(val host: String, val extra: String, @field:JsonProperty("stream_ttl") val ttl: Long = 0)

/**
 * 直播消息流连接凭证,不生成包含token的toString
 */
class LiveConnectionInfo(val roomId: String, val token: String, val servers: List<LiveMessageServer>)

/**
 * 直播消息流服务器
 */
data class LiveMessageServer(val host: String, @field:JsonProperty("wss_port") val port: Int)

/**
 * 主播公告
 */
data class LiveAnnouncement(
    val content: String,
    @field:JsonProperty("ctime") val time: String = "",
    @field:JsonProperty("ctime_text") val date: String = ""
)
