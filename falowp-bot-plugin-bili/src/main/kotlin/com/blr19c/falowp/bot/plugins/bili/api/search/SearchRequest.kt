package com.blr19c.falowp.bot.plugins.bili.api.search

/**
 * 视频搜索排序
 */
@Suppress("unused")
enum class VideoSearchOrder(val value: String) {
    RELEVANCE("totalrank"), VIEWS("click"), NEWEST("pubdate"), DANMAKU("dm"), FAVORITES("stow"), COMMENTS("scores")
}

/**
 * 视频时长筛选
 */
@Suppress("unused")
enum class VideoDuration(val value: Int) {
    ALL(0), UNDER_TEN_MINUTES(1), TEN_TO_THIRTY_MINUTES(2), THIRTY_TO_SIXTY_MINUTES(3), OVER_SIXTY_MINUTES(4)
}

/**
 * 视频搜索参数
 */
data class VideoSearchRequest(
    val keyword: String, val page: Int = 1, val order: VideoSearchOrder = VideoSearchOrder.RELEVANCE,
    val duration: VideoDuration = VideoDuration.ALL, val region: Int = 0
) {
    init {
        requireKeyword(keyword, page)
        require(region >= 0)
    }
}

/**
 * 用户搜索排序
 */
@Suppress("unused")
enum class UserSearchOrder(val value: String) { RELEVANCE("0"), FOLLOWERS("fans"), LEVEL("level") }

/**
 * 用户搜索类型
 */
@Suppress("unused")
enum class SearchUserType(val value: Int) { ALL(0), CREATOR(1), NORMAL(2), VERIFIED(3) }

/**
 * 用户搜索参数
 */
data class UserSearchRequest(
    val keyword: String, val page: Int = 1, val order: UserSearchOrder = UserSearchOrder.RELEVANCE,
    val ascending: Boolean = false, val type: SearchUserType = SearchUserType.ALL
) {
    init {
        requireKeyword(keyword, page)
    }
}

/**
 * 直播搜索排序
 */
@Suppress("unused")
enum class LiveSearchOrder(val value: String) { POPULARITY("online"), START_TIME("live_time") }

/**
 * 直播搜索参数
 */
data class LiveSearchRequest(
    val keyword: String,
    val page: Int = 1,
    val order: LiveSearchOrder = LiveSearchOrder.POPULARITY
) {
    init {
        requireKeyword(keyword, page)
    }
}

private fun requireKeyword(keyword: String, page: Int) {
    require(keyword.isNotBlank()) { "搜索关键词不能为空" }
    require(page in 1..50) { "搜索页码必须在1到50之间" }
}
