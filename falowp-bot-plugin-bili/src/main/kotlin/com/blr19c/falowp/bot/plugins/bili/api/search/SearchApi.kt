@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.search

import com.blr19c.falowp.bot.plugins.bili.api.client.*

/**
 * Web分类搜索,使用WBI及服务端设备标识,不解析页面HTML
 */
class SearchApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 综合搜索,分类结果保留平台顺序
     */
    suspend fun all(keyword: String): SearchOverview {
        require(keyword.isNotBlank())
        return decodeResponse(
            request.read(
                "/x/web-interface/wbi/search/all/v2", parameters("keyword" to keyword),
                signed = true, device = true
            )
        )
    }

    /**
     * 获取关键词联想
     */
    suspend fun suggest(keyword: String): List<SearchSuggestion> {
        require(keyword.isNotBlank())
        val result = request.read(
            "/main/suggest", parameters("term" to keyword), service = BiliService.SUGGEST, responseField = "result"
        )
        val tags = result.path("tag")
        if (result.isNull || result.isObject && (tags.isNull || tags.isMissingNode)) return emptyList()
        return decodeResponse(tags)
    }

    /**
     * 搜索视频,每页数量由平台固定为20
     */
    suspend fun videos(options: VideoSearchRequest): SearchPage<SearchVideo> = search(
        "video", options.keyword, options.page,
        parameters("order" to options.order.value, "duration" to options.duration.value, "tids" to options.region)
    )

    /**
     * 搜索用户,不涉及关注关系
     */
    suspend fun users(options: UserSearchRequest): SearchPage<SearchUser> = search(
        "bili_user", options.keyword, options.page,
        parameters(
            "order" to options.order.value, "order_sort" to if (options.ascending) 1 else 0,
            "user_type" to options.type.value
        )
    )

    /**
     * 搜索直播间
     */
    suspend fun liveRooms(options: LiveSearchRequest): SearchPage<SearchLiveRoom> = search(
        "live_room", options.keyword,
        options.page, parameters("order" to options.order.value)
    )

    private suspend inline fun <reified T : Any> search(
        type: String,
        keyword: String,
        page: Int,
        extra: Map<String, String>
    ): SearchPage<T> {
        return decodeResponse(
            request.read(
                "/x/web-interface/wbi/search/type",
                parameters("search_type" to type, "keyword" to keyword, "page" to page) + extra,
                signed = true,
                device = true
            )
        )
    }
}
