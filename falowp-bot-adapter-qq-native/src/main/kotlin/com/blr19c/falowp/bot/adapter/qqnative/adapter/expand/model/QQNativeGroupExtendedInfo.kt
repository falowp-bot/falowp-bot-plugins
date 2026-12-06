package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 群扩展资料，未返回的字段保持为空
 */
data class QQNativeGroupExtendedInfo(
    /**
     * 群号
     */
    val groupCode: String,

    /**
     * QQ 原生群 UIN，接口未返回时为空
     */
    val groupUin: String? = null,

    /**
     * 群名称，接口未返回时为空
     */
    val groupName: String? = null,

    /**
     * 群主的 QQ 原生 UID，接口未返回时为空
     */
    val ownerUid: String? = null,

    /**
     * 群主 QQ 号，接口未返回时为空
     */
    val ownerUin: String? = null,

    /**
     * 当前群成员数量，接口未返回时为空
     */
    val memberNum: Long? = null,

    /**
     * 群成员数量上限，接口未返回时为空
     */
    val maxMemberNum: Long? = null,

    /**
     * QQ 原生加群验证方式值，接口未返回时为空
     */
    val groupOption: Int? = null,

    /**
     * 加群验证问题，接口未返回时为空
     */
    val groupQuestion: String? = null,

    /**
     * 群简介，接口未返回时为空
     */
    val groupMemo: String? = null,

    /**
     * 群介绍文本，接口未返回时为空
     */
    val fingerMemo: String? = null,

    /**
     * 群介绍的富文本内容，接口未返回时为空
     */
    val richFingerMemo: String? = null,

    /**
     * 当前账号设置的群备注，接口未返回时为空
     */
    val remarkName: String? = null,

    /**
     * QQ 原生全员禁言时间值，接口未返回时为空
     */
    val shutUpAllTimestamp: Long? = null,

    /**
     * QQ 原生当前账号禁言时间值，接口未返回时为空
     */
    val shutUpMeTimestamp: Long? = null,

    /**
     * 当前账号是否置顶该群，接口未返回时为空
     */
    val isTop: Boolean? = null,

    /**
     * 群认证说明，接口未返回时为空
     */
    val certificationText: String? = null,

    /**
     * QQ 原生群标志位，接口未返回时为空
     */
    val groupFlag: Long? = null,

    /**
     * QQ 原生群扩展标志位，接口未返回时为空
     */
    val groupFlagExt: Long? = null,

    /**
     * QQ 原生群第三组扩展标志位，接口未返回时为空
     */
    val groupFlagExt3: Long? = null,

    /**
     * QQ 原生群第四组扩展标志位，接口未返回时为空
     */
    val groupFlagExt4: Long? = null,

    /**
     * QQ 原生群类型标志位，接口未返回时为空
     */
    val groupTypeFlag: Long? = null,

    /**
     * QQ 原生群权限标志位，接口未返回时为空
     */
    val privilegeFlag: Long? = null,

    /**
     * QQ 原生群安全等级，接口未返回时为空
     */
    val groupSecLevel: Int? = null,

    /**
     * 群扩展权限及设置，接口未返回时为空
     */
    val groupExt: QQNativeGroupExtendedSettings? = null
)

/**
 * 群扩展权限和设置
 */
data class QQNativeGroupExtendedSettings(
    /**
     * QQ 原生精华消息开关值，接口未返回时为空
     */
    val essentialMsgSwitch: Int? = null,

    /**
     * QQ 原生精华消息权限值，接口未返回时为空
     */
    val essentialMsgPrivilege: Int? = null,

    /**
     * QQ 原生邀请机器人开关值，接口未返回时为空
     */
    val inviteRobotSwitch: Int? = null,

    /**
     * QQ 原生成员邀请机器人开关值，接口未返回时为空
     */
    val inviteRobotMemberSwitch: Int? = null,

    /**
     * QQ 原生成员邀请机器人审核设置值，接口未返回时为空
     */
    val inviteRobotMemberExamine: Int? = null,

    /**
     * QQ 原生群广场开关值，接口未返回时为空
     */
    val groupSquareSwitch: Int? = null,

    /**
     * QQ 原生黑名单过期时间值，接口未返回时为空
     */
    val blacklistExpireTime: Long? = null,

    /**
     * QQ 原生群实时音视频限制值，接口未返回时为空
     */
    val isLimitGroupRtc: Int? = null,

    /**
     * 群幸运字符文本，接口未返回时为空
     */
    val luckyWord: String? = null,

    /**
     * 群幸运字符标识，接口未返回时为空
     */
    val luckyWordId: String? = null,

    /**
     * QQ 原生群自定义头像状态值，接口未返回时为空
     */
    val hasGroupCustomPortrait: Int? = null,

    /**
     * 群消息事件序号，接口未返回时为空
     */
    val msgEventSeq: String? = null,

    /**
     * 群待办序号，接口未返回时为空
     */
    val todoSeq: Long? = null,

    /**
     * QQ 原生已读消息消失时间值，接口未返回时为空
     */
    val viewedMsgDisappearTime: String? = null
)
