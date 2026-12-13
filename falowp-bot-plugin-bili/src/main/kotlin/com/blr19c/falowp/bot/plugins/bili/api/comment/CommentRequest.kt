package com.blr19c.falowp.bot.plugins.bili.api.comment

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicImage

/**
 * 评论区对象,type保留整数以支持平台新增业务,oid不是BV号
 */
data class CommentTarget(val oid: String, val type: Int = 1) {
    init {
        requireId(oid)
        require(type > 0)
    }

    @Suppress("unused")
    companion object {
        fun video(aid: String) = CommentTarget(aid, 1)
        fun textDynamic(id: String) = CommentTarget(id, 17)
        fun article(id: String) = CommentTarget(id, 12)
        fun album(id: String) = CommentTarget(id, 11)
    }
}

/**
 * 主评论排序
 */
@Suppress("unused")
enum class CommentOrder(val value: Int) { HOT(3), NEWEST(2) }

/**
 * 主评论游标请求,offset原样使用上一页返回的字符串
 */
data class CommentPageRequest(
    val target: CommentTarget,
    val offset: String = "",
    val order: CommentOrder = CommentOrder.HOT
)

/**
 * 发表评论,root与parent同时为空表示一级评论
 */
data class AddCommentRequest(
    val target: CommentTarget,
    val message: String,
    val root: String? = null,
    val parent: String? = null,
    val images: List<DynamicImage> = emptyList()
) {
    init {
        require((message.isNotBlank() || images.isNotEmpty()) && message.length <= 1000)
        require(images.size <= 9)
        require((root == null) == (parent == null)) { "回复评论需同时指定root和parent" }
        root?.let(::requireId)
        parent?.let(::requireId)
    }
}
