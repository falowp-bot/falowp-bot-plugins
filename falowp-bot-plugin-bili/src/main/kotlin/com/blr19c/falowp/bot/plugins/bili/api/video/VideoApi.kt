@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.*
import java.net.URI

/**
 * 视频资料、播放信息和观众操作,不下载视频或执行消息渲染
 */
class VideoApi internal constructor(private val request: BiliRequestExecutor) {
    val danmaku = DanmakuApi(request)

    suspend fun subtitle(track: VideoSubtitle): SubtitleDocument = decodeResponse(request.http.subtitle(track.url))

    /**
     * 按语言选择字幕,需要登录和缺少指定语言分别处理
     */
    suspend fun subtitle(player: VideoPlayer, language: String): SubtitleDocument? {
        require(language.isNotBlank())
        val track = player.subtitle?.subtitles?.firstOrNull { (val code = language, val url) ->
            code == language && url.isNotBlank()
        }
        if (track != null) return subtitle(track)
        if (player.subtitleRequiresLogin) throw BiliApiException(BiliErrorKind.AUTHENTICATION)
        return null
    }

    fun shortUrl(video: VideoId): String = when (video) {
        is VideoId.Av -> "https://b23.tv/av${video.value}"
        is VideoId.Bv -> "https://b23.tv/${video.value}"
    }

    /**
     * 使用BV号查询视频详情
     */
    suspend fun detail(bvid: String): BiliVideoInfo = detail(VideoId.Bv(bvid))

    /**
     * 使用AV或BV查询视频详情
     */
    suspend fun detail(video: VideoId): BiliVideoInfo = decodeResponse(
        request.read("/x/web-interface/wbi/view", video.parameters(), signed = true)
    )

    /**
     * 查询视频分P列表
     */
    suspend fun pages(video: VideoId): List<VideoPage> = decodeResponse(
        request.read("/x/player/pagelist", video.parameters())
    )

    /**
     * 获取视频预览拼图及截取时间表,默认首个分P
     */
    suspend fun snapshots(video: VideoId, cid: String? = null): VideoSnapshots {
        cid?.let(::requireId)
        val data = request.read(
            "/x/player/videoshot", video.parameters() + parameters("index" to 1, "cid" to cid)
        )
        return decodeResponse<VideoSnapshots>(data).withAbsoluteUrls()
    }

    /**
     * 按时间段统计当前可见的弹幕池,不代表全部历史弹幕
     */
    suspend fun danmakuTrend(cid: String, intervalSeconds: Int = 5): DanmakuTrend {
        requireId(cid)
        require(intervalSeconds > 0)
        val xml = request.http.request(request.http.config.apiBase, "/x/v1/dm/list.so", mapOf("oid" to cid))
        return parseDanmakuTrend(xml, cid, intervalSeconds)
    }

    /**
     * 查询完整简介
     */
    suspend fun description(video: VideoId): String = decodeResponse(
        request.read("/x/web-interface/archive/desc", video.parameters())
    )

    /**
     * 查询相关推荐
     */
    suspend fun related(video: VideoId): List<BiliVideoInfo> = decodeResponse(
        request.read("/x/web-interface/archive/related", video.parameters())
    )

    /**
     * 查询视频标签
     */
    suspend fun tags(video: VideoId, cid: String? = null): List<VideoTag> {
        cid?.let(::requireId)
        val data = request.read(
            "/x/web-interface/view/detail/tag", video.parameters() + parameters("cid" to cid), authenticated = true
        )
        return if (data.isNull) emptyList() else decodeResponse(data)
    }

    /**
     * 查询热门视频,返回服务端的结束标记
     */
    suspend fun popular(page: PageRequest = PageRequest()): PopularVideos {
        require(page.size <= 50)
        return decodeResponse(
            request.read(
                "/x/web-interface/popular",
                parameters("pn" to page.number, "ps" to page.size)
            )
        )
    }

    /**
     * 查询排行榜,分区为0表示全站
     */
    suspend fun ranking(region: Int = 0): VideoRanking {
        require(region >= 0)
        return decodeResponse(request.read("/x/web-interface/ranking/v2", parameters("rid" to region, "type" to "all")))
    }

    /**
     * 获取播放器字幕、章节与登录权限信息
     */
    suspend fun player(video: VideoId, cid: String): VideoPlayer {
        requireId(cid)
        return decodeResponse(request.read("/x/player/wbi/v2", video.parameters() + ("cid" to cid), signed = true))
    }

    /**
     * 获取播放地址,实际画质由账号权限决定,不自动提升权限或下载媒体
     */
    suspend fun playUrl(options: VideoPlayRequest): VideoPlayUrl {
        val id = when (val video = options.video) {
            is VideoId.Av -> mapOf("avid" to video.value)
            is VideoId.Bv -> mapOf("bvid" to video.value)
        }
        return decodeResponse(
            request.read(
                "/x/player/wbi/playurl", id + parameters(
                    "cid" to options.cid, "qn" to options.quality, "fnval" to options.format.value,
                    "fnver" to 0, "fourk" to if (options.allow4k) 1 else 0, "platform" to "pc",
                    "gaia_source" to "view-card"
                ), signed = true
            )
        )
    }

    /**
     * 查询近期点赞状态,平台接口不保证包含久远的点赞记录
     */
    suspend fun recentlyLiked(video: VideoId): Boolean = decodeResponse<Int>(
        request.read("/x/web-interface/archive/has/like", video.parameters(), authenticated = true)
    ) == 1

    /**
     * 点赞或取消点赞,不会自动重试
     */
    suspend fun like(video: VideoId, liked: Boolean = true) {
        request.write(
            "/x/web-interface/archive/like",
            video.parameters() + ("like" to if (liked) "1" else "2"),
            device = true
        )
    }

    /**
     * 查询已投币数量
     */
    suspend fun coins(video: VideoId): Int = request.read(
        "/x/web-interface/archive/coins", video.parameters(), authenticated = true
    ).requiredInt("multiply")

    /**
     * 投币,只在调用方明确调用时执行
     */
    suspend fun addCoins(video: VideoId, count: Int = 1, like: Boolean = false) {
        require(count in 1..2)
        request.write(
            "/x/web-interface/coin/add", video.parameters() + parameters(
                "multiply" to count, "select_like" to if (like) 1 else 0
            ), device = true
        )
    }

    /**
     * 获取视频摘要,无摘要时support返回false
     */
    suspend fun summary(bvid: String): BiliVideoAiSummary = summary(VideoId.Bv(bvid))

    /**
     * 获取指定分P的摘要,未指定cid时使用视频详情中的默认分P
     */
    suspend fun summary(video: VideoId, cid: String? = null): BiliVideoAiSummary = summary(detail(video), cid)

    /**
     * 已有视频详情时直接查询摘要
     */
    suspend fun summary(video: BiliVideoInfo, cid: String? = null): BiliVideoAiSummary {
        cid?.let(::requireId)
        (val bvid, val defaultCid = cid, val owner) = video
        val data = request.read(
            "/x/web-interface/view/conclusion/get", parameters(
                "bvid" to bvid, "cid" to (cid ?: defaultCid), "up_mid" to owner.mid,
                "web_location" to "333.788"
            ), signed = true
        )
        val code = data.requiredInt("code")
        val result = data.path("model_result")
        if (result.isMissingNode || result.isNull) {
            if (code == 0) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            return BiliVideoAiSummary(code = code, stid = data.path("stid").asString(""))
        }
        return decodeResponse(data)
    }

    /**
     * 解析BV号或B站分享链接,短链最多跟随四次站内跳转
     */
    suspend fun resolveBvid(value: String): String? {
        val pattern = Regex("BV[0-9A-Za-z]{10}")
        if (pattern.matches(value)) return value
        var uri = try {
            URI(value)
        } catch (_: Exception) {
            return null
        }
        repeat(5) {
            if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443) || uri.host !in setOf(
                    "b23.tv",
                    "www.bilibili.com",
                    "bilibili.com",
                    "m.bilibili.com"
                )
            ) return null
            Regex("/video/(BV[0-9A-Za-z]{10})(?:/|$)").find(uri.path)?.let { return it.groupValues[1] }
            val location = request.http.redirect(uri.toString()) ?: return null
            uri = try {
                uri.resolve(location)
            } catch (_: IllegalArgumentException) {
                throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            }
        }
        return null
    }

}
