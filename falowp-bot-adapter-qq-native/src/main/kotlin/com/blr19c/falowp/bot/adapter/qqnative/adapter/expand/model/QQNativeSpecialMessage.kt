package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

import com.blr19c.falowp.bot.system.api.SendMessage
import tools.jackson.databind.JsonNode
import java.net.URI

/**
 * 待发送的离线文件，folderId 仅用于群文件目录
 */
data class QQNativeFileMessage(
    /**
     * 待上传文件的资源地址
     */
    val uri: URI,

    /**
     * 发送时显示的文件名
     */
    val name: String,

    /**
     * 目标群文件目录标识，空字符串使用默认目录，私聊不使用此字段
     */
    val folderId: String = ""
) : SendMessage {
    init {
        require(name.isNotBlank()) { "文件名不能为空" }
    }
}

/**
 * 商城表情，id、packageId 和 key 从接收消息读取
 */
data class QQNativeMarketFaceMessage(
    /**
     * 接收消息中的商城表情标识
     */
    val id: String,

    /**
     * 商城表情所属包标识
     */
    val packageId: Long,

    /**
     * 接收消息中的商城表情密钥
     */
    val key: String,

    /**
     * 表情显示名称
     */
    val name: String = "[商城表情]"
) : SendMessage {
    init {
        require(id.matches(Regex("[a-fA-F0-9]{32}")) && packageId > 0 && key.isNotBlank()) { "商城表情参数无效" }
    }
}

/**
 * 骰子或猜拳消息，result 为空时由 QQ 生成结果
 */
data class QQNativeGameMessage(
    /**
     * 是否为骰子，为 false 时发送猜拳
     */
    val dice: Boolean,

    /**
     * 指定游戏结果，骰子为 1 至 6，猜拳为 1 至 3，为空时由 QQ 生成
     */
    val result: Int? = null
) : SendMessage {
    init {
        require(result == null || result in 1..if (dice) 6 else 3) { "游戏结果超出范围" }
    }
}

/**
 * 已读取的原始消息元素，仅在绑定账号内使用
 */
class QQNativeOriginalMessage internal constructor(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 仅供模块内部发送使用的原始消息元素
     */
    internal val message: JsonNode
) : SendMessage
