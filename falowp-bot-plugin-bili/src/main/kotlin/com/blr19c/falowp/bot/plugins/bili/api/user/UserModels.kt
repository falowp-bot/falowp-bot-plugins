package com.blr19c.falowp.bot.plugins.bili.api.user

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 用户资料及关联的直播间
 */
data class BiliUserInfo(
    val mid: String,
    val name: String,
    val face: String = "",
    val sign: String = "",
    val level: Int = 0,
    @field:JsonProperty("live_room") val liveRoom: LiveRoom? = null,
)

/**
 * 用户空间中的直播间状态
 */
data class LiveRoom(
    @field:JsonProperty("roomid") val roomId: String,
    val roomStatus: Boolean = false,
    val liveStatus: Boolean = false,
    val title: String = "",
    val url: String = "",
    val cover: String = "",
)
