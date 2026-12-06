package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 资料点赞用户及本次统计
 */
data class QQNativeProfileLikeUser(
    /**
     * 点赞用户的 QQ 原生 UID
     */
    val uid: String,

    /**
     * 点赞用户 QQ 号，接口未返回时为空
     */
    val uin: String? = null,

    /**
     * 点赞用户昵称，接口未返回时为空
     */
    val nick: String? = null,

    /**
     * 用户年龄，接口未返回时为空
     */
    val age: Int? = null,

    /**
     * QQ 原生性别值，接口未返回时为空
     */
    val gender: Int? = null,

    /**
     * 接口统计的点赞次数，接口未返回时为空
     */
    val count: Long? = null,

    /**
     * 当前可用点赞次数，接口未返回时为空
     */
    val bAvailableCnt: Int? = null,

    /**
     * 今日已点赞次数，接口未返回时为空
     */
    val bTodayVotedCnt: Int? = null,

    /**
     * QQ 原生自定义标识，接口未返回时为空
     */
    val customId: Int? = null,

    /**
     * 礼物数量，接口未返回时为空
     */
    val giftCount: Int? = null,

    /**
     * 是否为好友，接口未返回时为空
     */
    val isFriend: Boolean? = null,

    /**
     * 是否为超级会员，接口未返回时为空
     */
    val isSvip: Boolean? = null,

    /**
     * 是否为会员，接口未返回时为空
     */
    val isvip: Boolean? = null,

    /**
     * QQ 返回的 lastCharged 原始统计值，接口未返回时为空
     */
    val lastCharged: Long? = null,

    /**
     * QQ 返回的最近点赞时间值，接口未返回时为空
     */
    val latestTime: Long? = null,

    /**
     * QQ 原生点赞来源值，接口未返回时为空
     */
    val src: Int? = null
)
