package com.blr19c.falowp.bot.plugins.bili.api.user

import com.blr19c.falowp.bot.plugins.bili.api.client.parameters
import com.blr19c.falowp.bot.plugins.bili.api.client.requireId
import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentTarget
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 投稿排序
 */
@Suppress("unused")
enum class UserVideoOrder(val value: String) {
    NEWEST("pubdate"), VIEWS("click"), FAVORITES("stow")
}

/**
 * 查询用户投稿
 *
 * @param uid UP主UID
 * @param region 分区ID,0表示全部
 */
data class UserVideoRequest(
    val uid: String,
    val page: PageRequest = PageRequest(),
    val order: UserVideoOrder = UserVideoOrder.NEWEST,
    val keyword: String? = null,
    val region: Int = 0
) {
    init {
        requireId(uid)
        require(region >= 0)
    }

    internal fun parameters(): Map<String, String> = parameters(
        "mid" to uid, "pn" to page.number, "ps" to page.size, "order" to order.value,
        "keyword" to keyword, "tid" to region
    )
}

/**
 * 投稿列表中的视频
 */
data class UserVideo(
    val aid: String,
    val bvid: String,
    val title: String,
    val author: String,
    val mid: String,
    val created: Long,
    @field:JsonProperty("pic") val cover: String = "",
    val description: String = "",
    val length: String = ""
) {
    @Suppress("unused")
    val commentTarget: CommentTarget get() = CommentTarget.video(aid)
}
