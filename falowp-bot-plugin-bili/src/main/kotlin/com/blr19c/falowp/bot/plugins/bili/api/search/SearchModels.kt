package com.blr19c.falowp.bot.plugins.bili.api.search

import com.blr19c.falowp.bot.plugins.bili.api.client.decodeResponse
import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls
import tools.jackson.databind.JsonNode

/**
 * 搜索分页,结果标题保留平台的关键词高亮标记,展示时需按文本处理或清理HTML
 */
data class SearchPage<T>(
    val page: Int,
    @param:JsonAlias("pagesize", "page_size") val pageSize: Int = 20,
    @field:JsonProperty("numResults") val total: Long,
    @field:JsonProperty("numPages") val totalPages: Int,
    @field:JsonProperty("result") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val items: List<T> = emptyList()
) {
    @Suppress("unused")
    val hasMore: Boolean get() = page < totalPages
}

/**
 * 视频搜索结果
 */
data class SearchVideo(
    val aid: String, val bvid: String, val title: String, val author: String, val mid: String,
    @field:JsonProperty("pic") val cover: String = "", val description: String = "",
    @field:JsonProperty("arcurl") val url: String = "", val duration: String = "",
    val play: Long = 0, @field:JsonProperty("video_review") val danmaku: Long = 0, val pubdate: Long = 0
)

/**
 * 用户搜索结果
 */
data class SearchUser(
    val mid: String, val uname: String, val usign: String = "", val upic: String = "",
    val fans: Long = 0, val videos: Long = 0, val level: Int = 0
)

/**
 * 直播间搜索结果
 */
data class SearchLiveRoom(
    val roomid: String, val uid: String, val uname: String, val title: String,
    val cover: String = "", @field:JsonProperty("user_cover") val userCover: String = "", val online: Long = 0,
    @field:JsonProperty("live_status") val liveStatus: Int = 0
)

/**
 * 综合搜索的首屏结果,其他分类可通过groups自行解析
 */
@Suppress("unused")
data class SearchOverview(
    @field:JsonProperty("result") @field:JsonSetter(nulls = Nulls.AS_EMPTY) val groups: List<SearchGroup>,
    @field:JsonProperty("top_tlist") val counts: Map<String, Long> = emptyMap(),
    val page: Int = 1,
    @field:JsonProperty("numPages") val totalPages: Int? = null
) {
    val videos: List<SearchVideo> get() = entries("video")
    val users: List<SearchUser> get() = entries("bili_user")
    val liveRooms: List<SearchLiveRoom> get() = entries("live_room")

    private inline fun <reified T : Any> entries(type: String): List<T> =
        groups.filter { it.type == type }.flatMap { it.data }.map { decodeResponse<T>(it) }
}

/**
 * 综合搜索分类
 */
data class SearchGroup(
    @field:JsonProperty("result_type") val type: String,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val data: List<JsonNode> = emptyList()
)

/**
 * 搜索联想词
 */
data class SearchSuggestion(val value: String, val term: String, val name: String = "")

data class SearchDefault(
    @field:JsonProperty("show_name") val display: String,
    val name: String = "",
    val url: String = "",
)

data class TrendingKeyword(
    val keyword: String,
    @field:JsonProperty("show_name") val display: String = "",
    val icon: String = "",
)
