package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model


/**
 * 消息表情回应的分页结果，包含回应用户与后续请求游标
 */
data class QQNativeEmojiLikes(
    /**
     * QQ 原生接口结果码
     */
    val result: Int,

    /**
     * 本页使用该表情回应的用户列表
     */
    val emojiLikesList: List<QQNativeEmojiLikeUser>,

    /**
     * 原生续页游标，查询下一页时原样传回
     */
    val cookie: String,

    /**
     * 是否为最后一页
     */
    val isLastPage: Boolean,

    /**
     * 是否为第一页
     */
    val isFirstPage: Boolean,

    /**
     * 续页所需的会话及消息定位信息，未绑定查询时为空
     */
    val query: QQNativeEmojiLikeQuery? = null
)


/**
 * 表情回应续页请求，保存会话与消息定位信息
 */
data class QQNativeEmojiLikeQuery(
    /**
     * 被回应的消息标识
     */
    val messageId: String,

    /**
     * 回应表情标识
     */
    val emojiId: String,

    /**
     * QQ 原生回应表情类型
     */
    val emojiType: String,

    /**
     * 目标会话标识，群聊为群号，私聊为对方用户标识
     */
    val target: String,

    /**
     * 是否为群聊会话
     */
    val group: Boolean,

    /**
     * 每页请求数量
     */
    val count: Int
)

/**
 * 消息表情回应的用户
 */
data class QQNativeEmojiLikeUser(
    /**
     * QQ 返回的用户 tinyId，不能直接作为 QQ 号使用
     */
    val tinyId: String,

    /**
     * 回应用户昵称
     */
    val nickName: String,

    /**
     * 回应用户头像地址
     */
    val headUrl: String
)
