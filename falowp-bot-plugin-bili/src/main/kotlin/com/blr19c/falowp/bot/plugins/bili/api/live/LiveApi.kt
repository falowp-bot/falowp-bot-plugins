@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.live

import com.blr19c.falowp.bot.plugins.bili.api.auth.BiliCookies
import com.blr19c.falowp.bot.plugins.bili.api.client.*
import io.ktor.http.Url

/**
 * 直播房间、播放地址、弹幕发送和消息流
 */
class LiveApi internal constructor(
    private val request: BiliRequestExecutor, private val cookies: BiliCookies
) {
    val manage = LiveManagementApi(request)

    /**
     * 查询直播间详情,支持短号
     */
    suspend fun room(roomId: String): LiveRoomDetail {
        requireId(roomId)
        return decodeResponse(
            request.read(
                "/room/v1/Room/get_info",
                parameters("room_id" to roomId),
                service = BiliService.LIVE
            )
        )
    }

    /**
     * 按主播UID查询公告,未设置公告时返回null
     */
    suspend fun announcement(uid: String): LiveAnnouncement? {
        requireId(uid)
        val news = request.read(
            "/live_user/v1/Master/info", parameters("uid" to uid), service = BiliService.LIVE
        ).path("room_news")
        if (news.isNull || news.isMissingNode) return null
        return decodeResponse<LiveAnnouncement>(news).takeIf { it.content.isNotBlank() }
    }

    /**
     * 解析真实直播间号和可见状态
     */
    suspend fun initializeRoom(roomId: String): LiveRoomIdentity {
        requireId(roomId)
        return decodeResponse(
            request.read(
                "/room/v1/Room/room_init",
                parameters("id" to roomId),
                service = BiliService.LIVE
            )
        )
    }

    /**
     * 批量查询UP直播状态,每批最多50个UID,只返回已开通的直播间
     */
    suspend fun rooms(uids: List<String>): List<BiliRoomInfo> {
        uids.forEach(::requireId)
        val endpoint = BiliEndpoint<Map<String, BiliRoomInfo>>(
            "/room/v1/Room/get_status_info_by_uids",
            BiliService.LIVE, BiliMethod.POST, bodyFormat = BiliBodyFormat.JSON
        ) { data ->
            // 整批都没有直播间时返回空数组，混合查询时只返回有直播间的 UID
            when {
                data.isObject -> decodeResponse(data)
                data.isArray && data.isEmpty -> emptyMap()
                else -> throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            }
        }
        return uids.distinct().chunked(50).flatMap { batch ->
            request.execute(endpoint, body = mapOf("uids" to batch)).values
        }
    }

    /**
     * 查询直播流地址,账号权限和平台返回结果决定实际清晰度
     */
    suspend fun playUrl(options: LivePlayRequest): LivePlayInfo = decodeResponse(
        request.read(
            "/xlive/web-room/v2/index/getRoomPlayInfo", parameters(
                "room_id" to options.roomId,
                "protocol" to "0,1", "format" to "0,1,2", "codec" to "0,1", "qn" to options.quality,
                "platform" to "web", "ptype" to 8, "only_audio" to if (options.onlyAudio) 1 else 0
            ), service = BiliService.LIVE
        )
    )

    /**
     * 发送普通弹幕,写请求不自动重试
     */
    suspend fun sendMessage(
        roomId: String,
        text: String,
        color: Int = 0xffffff,
        fontSize: Int = 25,
        mode: Int = 1
    ) {
        requireId(roomId)
        require(text.isNotBlank() && color in 0..0xffffff && fontSize in 12..64 && mode > 0)
        request.write(
            "/msg/send", parameters(
                "roomid" to roomId, "msg" to text, "bubble" to 0, "mode" to mode,
                "color" to color, "fontsize" to fontSize, "rnd" to System.currentTimeMillis() / 1000
            ), BiliService.LIVE
        )
    }

    /**
     * 查询消息流连接凭证,自动解析短号并初始化设备标识
     */
    suspend fun connectionInfo(roomId: String): LiveConnectionInfo {
        val identity = initializeRoom(roomId)
        val data = request.read(
            "/xlive/web-room/v1/index/getDanmuInfo", parameters(
                "id" to identity.roomId, "type" to 0, "web_location" to "444.8"
            ), signed = true, service = BiliService.LIVE, device = true
        )
        val servers =
            decodeResponse<List<LiveMessageServer>>(data.path("host_list")).distinct().filter { (val host, val port) ->
                host.matches(Regex("[a-zA-Z0-9.-]+[.]bilibili[.]com")) && port in 1..65535
            }
        if (servers.isEmpty()) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
        return LiveConnectionInfo(identity.roomId, data.requiredText("token"), servers)
    }

    /**
     * 接收直播消息流,取消协程即可断开,重连由调用方决定
     */
    suspend fun connect(roomId: String, onMessage: suspend (BiliLiveStreamMessage) -> Unit) {
        val info = connectionInfo(roomId)
        val session = cookies.get(Url(request.http.config.liveBase + "/"))
        val uid = session.firstOrNull { it.name == "DedeUserID" }?.value?.toLongOrNull() ?: 0
        val buvid =
            session.firstOrNull { it.name == "buvid3" }?.value ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val id = info.roomId.toLongOrNull() ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        for ([index, server] in info.servers.withIndex()) {
            val [host, port] = server
            val stream = BiliLiveStream(request.http.client, id, uid, info.token, buvid, host, port)
            val header = cookies.header(Url("wss://$host:$port/sub"))
            try {
                stream.connect(request.http.config.timeoutMillis, header, onMessage)
                return
            } catch (ex: BiliApiException) {
                if (stream.authenticated || ex.kind !in setOf(BiliErrorKind.NETWORK, BiliErrorKind.TIMEOUT)) throw ex
                if (index == info.servers.lastIndex) throw ex
            }
        }
    }
}
