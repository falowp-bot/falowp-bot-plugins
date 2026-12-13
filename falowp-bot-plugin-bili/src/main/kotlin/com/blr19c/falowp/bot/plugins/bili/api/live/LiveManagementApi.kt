@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.live

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 主播和房管操作,开播只返回推流参数,不启动推流程序
 */
class LiveManagementApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 开播或修改分区时传入子分区编号
     */
    suspend fun areas(): List<LiveAreaGroup> =
        decodeResponse(request.read("/room/v1/Area/getList", service = BiliService.LIVE))

    /**
     * 使用网页Cookie更新公告,空字符串清空公告
     */
    suspend fun updateAnnouncement(roomId: String, uid: String, content: String) {
        requireId(roomId)
        requireId(uid)
        require(content.length <= 60)
        write(
            "/xlive/app-blink/v1/index/updateRoomNews", "room_id" to roomId, "uid" to uid, "content" to content
        )
    }

    suspend fun update(roomId: String, title: String? = null, areaId: Int? = null) {
        requireId(roomId)
        require(title != null || areaId != null)
        require(title == null || title.isNotBlank() && title.length <= 40)
        require(areaId == null || areaId > 0)
        write("/room/v1/Room/update", "room_id" to roomId, "title" to title, "area_id" to areaId, "platform" to "web")
    }

    /**
     * 仅使用网页会话,需要平台验证时由调用方在网页完成
     */
    suspend fun start(roomId: String, areaId: Int): LiveStart {
        requireId(roomId)
        require(areaId > 0)
        val data = write("/room/v1/Room/startLive", "room_id" to roomId, "area_v2" to areaId, "platform" to "pc")
        val stream = data.path("rtmp")
        return LiveStart(
            data.requiredText("status"), data.requiredInt("change") == 1,
            stream.requiredText("addr"), stream.requiredText("code")
        )
    }

    suspend fun stop(roomId: String): LiveStop {
        requireId(roomId)
        val data = write("/room/v1/Room/stopLive", "room_id" to roomId, "platform" to "pc")
        return LiveStop(data.requiredText("status"), data.requiredInt("change") == 1)
    }

    /**
     * 禁言时长按小时计算,0表示本场直播,-1表示永久
     */
    suspend fun mute(roomId: String, uid: String, hours: Int, message: String? = null) {
        requireId(roomId)
        requireId(uid)
        require(hours >= -1)
        write(
            "/xlive/web-ucenter/v1/banned/AddSilentUser", "room_id" to roomId, "tuid" to uid,
            "hour" to hours, "mobile_app" to "web", "msg" to message
        )
    }

    suspend fun muted(roomId: String, page: Int = 1): MutedPage {
        requireId(roomId)
        require(page > 0)
        val result = write("/xlive/web-ucenter/v1/banned/GetSilentUserList", "room_id" to roomId, "ps" to page)
        val values = result.path("data")
        val count = result.requiredInt("total")
        if (!values.isArray && !(count == 0 && values.isNull)) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val items = values.asIterable().map {
            MuteRecord(
                it.requiredText("id"), it.requiredText("tuid"), it.path("tname").asString(""), it.path("ctime").asString("")
            )
        }
        return MutedPage(items, count, result.requiredInt("total_page"))
    }

    /**
     * 按禁言记录编号解除禁言
     */
    suspend fun unmute(roomId: String, recordId: String) {
        requireId(roomId)
        requireId(recordId)
        write("/banned_service/v1/Silent/del_room_block_user", "roomid" to roomId, "id" to recordId)
    }

    private suspend fun write(path: String, vararg fields: Pair<String, Any?>) =
        request.write(path, parameters(*fields), BiliService.LIVE)
}

/**
 * 推流密钥不参与toString
 */
class LiveStart(val status: String, val changed: Boolean, val address: String, val streamKey: String)

data class LiveStop(val status: String, val changed: Boolean)

data class MutedPage(val items: List<MuteRecord>, val total: Int, val pages: Int)

data class MuteRecord(val id: String, val uid: String, val name: String, val createdAt: String)

data class LiveAreaGroup(
    val id: Int, val name: String,
    @field:JsonProperty("list") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val areas: List<LiveArea> = emptyList()
)

data class LiveArea(val id: Int, val name: String)
