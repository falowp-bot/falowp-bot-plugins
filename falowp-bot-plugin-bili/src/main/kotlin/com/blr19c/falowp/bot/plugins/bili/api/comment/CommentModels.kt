package com.blr19c.falowp.bot.plugins.bili.api.comment

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 评论条目,保留回复层级、发送状态与当前账号操作状态
 */
data class BiliComment(
    val rpid: String, val oid: String, val type: Int, val mid: String,
    val content: CommentContent, val member: CommentAuthor,
    val root: String = "0", val parent: String = "0", val ctime: Long = 0,
    val like: Long = 0, val rcount: Long = 0, val state: Int = 0, val action: Int = 0,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val replies: List<BiliComment> = emptyList()
)

/**
 * 评论正文
 */
data class CommentContent(
    val message: String,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val pictures: List<CommentPicture> = emptyList()
)

data class CommentPicture(
    @field:JsonProperty("img_src") val url: String,
    @field:JsonProperty("img_width") val width: Int,
    @field:JsonProperty("img_height") val height: Int,
    @field:JsonProperty("img_size") val size: Double? = null,
)

/**
 * 评论作者
 */
data class CommentAuthor(val mid: String, val uname: String, val avatar: String = "", val sign: String = "")

/**
 * 主评论分页结果,置顶与热评单独保留,不混入普通分页列表
 */
data class CommentPage(
    val items: List<BiliComment>, val pinned: List<BiliComment>, val hot: List<BiliComment>,
    val nextOffset: String?, val hasMore: Boolean, val total: Long?
)

/**
 * 评论发送结果,状态不等同于对其他用户可见
 */
data class AddedComment(
    val rpid: String, val reply: BiliComment? = null,
    @field:JsonProperty("success_toast") val toast: String = "",
    @field:JsonProperty("need_captcha") val needsCaptcha: Boolean = false
)
