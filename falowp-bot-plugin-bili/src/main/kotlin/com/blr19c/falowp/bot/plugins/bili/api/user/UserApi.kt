package com.blr19c.falowp.bot.plugins.bili.api.user

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult

/**
 * 用户资料接口
 */
class UserApi internal constructor(private val request: BiliRequestExecutor) {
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
    @Suppress("unused")
    suspend fun videos(options: UserVideoRequest): PageResult<UserVideo> {
        val data = request.read(
            "/x/space/wbi/arc/search",
            options.parameters(),
            signed = true, device = true
        )
        val items = data.path("list").path("vlist")
        val total = data.path("page").requiredInt("count").toLong()
        return PageResult(if (items.isNull) emptyList() else decodeResponse(items), options.page, total)
    }
}
