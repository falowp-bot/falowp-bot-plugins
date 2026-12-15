@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.user

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult

/**
 * 用户资料接口
 */
class UserApi internal constructor(private val request: BiliRequestExecutor) {
    private val videosGuard = BiliQueryGuard()

    /**
     * 空间播放、阅读和获赞统计
     */
    suspend fun statistics(uid: String): UserStatistics {
        requireId(uid)
        val data = request.read("/x/space/upstat", parameters("mid" to uid), signed = true)
        if (!data.isObject) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        //账号隐藏统计或未登录时可能只返回空对象,不能当成零次播放
        return UserStatistics(
            data.path("archive").path("view").asString("").toLongOrNull(),
            data.path("article").path("view").asString("").toLongOrNull(),
            data.path("likes").asString("").toLongOrNull()
        )
    }

    suspend fun notice(uid: String): String {
        requireId(uid)
        return request.read("/x/space/notice", parameters("mid" to uid)).asString("")
    }

    suspend fun updateNotice(text: String) {
        request.write("/x/space/notice/set", parameters("notice" to text))
    }

    suspend fun pinnedVideo(uid: String): SpaceVideo? {
        requireId(uid)
        val endpoint = BiliEndpoint("/x/space/top/arc", responseField = null, allowCodes = setOf(53016)) {
            if (it.requiredInt("code") == 53016) null else decodeResponse<SpaceVideo>(it.path("data"))
        }
        return request.execute(endpoint, parameters("vmid" to uid))
    }

    suspend fun masterpieces(uid: String): List<SpaceVideo> {
        requireId(uid)
        val data = request.read("/x/space/masterpiece", parameters("vmid" to uid))
        return if (data.isNull) emptyList() else decodeResponse(data)
    }

    suspend fun pinVideo(aid: String, reason: String = "") {
        requireId(aid)
        request.write("/x/space/top/arc/set", parameters("aid" to aid, "reason" to reason))
    }

    suspend fun unpinVideo() {
        request.write("/x/space/top/arc/cancel", emptyMap())
    }

    suspend fun masterpiece(aid: String, enabled: Boolean, reason: String = "") {
        requireId(aid)
        val action = if (enabled) "add" else "cancel"
        request.write("/x/space/masterpiece/$action", parameters("aid" to aid, "reason" to reason.takeIf { enabled }))
    }

    /**
     * 获取用户资料及直播间信息
     */
    suspend fun profile(uid: String): BiliUserInfo {
        requireId(uid)
        val endpoint = biliJsonEndpoint<BiliUserInfo>("/x/space/wbi/acc/info", signed = true, device = true)
        return request.execute(endpoint, mapOf("mid" to uid))
    }

    /**
     * 分页查询UP主的视频投稿
     */
    suspend fun videos(options: UserVideoRequest): PageResult<UserVideo> = videosGuard.query {
        val data = request.read("/x/space/wbi/arc/search", options.parameters(), signed = true, device = true)
        val items = data.path("list").path("vlist")
        val total = data.path("page").requiredInt("count").toLong()
        PageResult(if (items.isNull) emptyList() else decodeResponse(items), options.page, total)
    }
}

data class UserStatistics(val views: Long?, val reads: Long?, val likes: Long?)

data class SpaceVideo(val aid: String, val bvid: String, val title: String, val pic: String = "", val reason: String = "")
