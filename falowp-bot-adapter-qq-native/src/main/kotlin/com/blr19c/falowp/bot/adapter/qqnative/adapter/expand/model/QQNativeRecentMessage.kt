package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 最近消息定位信息，可用于查询完整消息或撤回
 */
data class QQNativeRecentMessage(
    /**
     * QQ 原生消息标识，用于读取完整消息或撤回
     */
    val msgId: String,

    /**
     * QQ 原生消息序号
     */
    val msgSeq: String,

    /**
     * QQ 原生消息时间文本
     */
    val msgTime: String,

    /**
     * 发送者 QQ 号，接口未返回时为空
     */
    val senderUin: String?,

    /**
     * 原生会话标识，私聊为对方 UID，群聊为群号
     */
    val peerUid: String,

    /**
     * QQ 原生会话类型，1 为私聊，2 为群聊
     */
    val chatType: Int,

    /**
     * 发送者昵称，接口未返回时为空字符串
     */
    val sendNickName: String = ""
)
