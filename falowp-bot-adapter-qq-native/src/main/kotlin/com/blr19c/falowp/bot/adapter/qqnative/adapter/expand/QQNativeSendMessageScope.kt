package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeCardMessage
import com.blr19c.falowp.bot.adapter.qqnative.adapter.message.partition
import com.blr19c.falowp.bot.adapter.qqnative.adapter.qqNative
import com.blr19c.falowp.bot.system.api.MessageDsl
import com.blr19c.falowp.bot.system.api.SendMessage
import tools.jackson.databind.JsonNode

/**
 * 在当前机器人账号上下文中构建分享消息
 */
@MessageDsl
class QQNativeSendMessageScope(val builder: SendMessage.Builder, private val account: QQNativeBotApi?) {
    /**
     * 只有查询分享卡片或历史消息时才需要登录账号
     */
    val api: QQNativeBotApi
        get() = requireNotNull(account) { "此操作需要在机器人上下文中构建消息或明确提供账号" }

    /**
     * 骰子和猜拳结果可选，省略时由平台随机选择
     */
    fun dice(result: Int? = null) = builder.diceMessage(result)

    fun rps(result: Int? = null) = builder.rpsMessage(result)

    /**
     * 商城表情保留原始包标识和密钥
     */
    fun marketFace(id: String, packageId: Long, key: String, name: String = "[商城表情]") =
        builder.marketFaceMessage(id, packageId, key, name)

    /**
     * 在同一条消息链中开始下一条记录
     */
    @Suppress("unused")
    fun partition() = builder.partition()

    /**
     * 追加自定义 Ark 卡片；构建器会复制 JSON，避免后续修改影响消息
     *
     * @param card 查询或构建得到的卡片
     */
    fun customCardMessage(card: QQNativeCardMessage) {
        builder.customCardMessage(card)
    }

    /**
     * 追加自定义 Ark 原始内容
     */
    fun customCardMessage(json: JsonNode) {
        builder.customCardMessage(json)
    }

    /**
     * 追加指定用户的分享卡片
     */
    suspend fun shareUserMessage(userId: String) {
        customCardMessage(api.arkSharePeer(userId))
    }

    /**
     * 追加指定群的分享卡片
     */
    suspend fun shareGroupMessage(groupId: String) {
        customCardMessage(api.arkShareGroup(groupId))
    }

    /**
     * 追加预设类型的小程序分享卡片
     */
    suspend fun cardMessage(type: String, title: String, desc: String, picUrl: String, jumpUrl: String) {
        customCardMessage(api.getMiniAppArk(type, title, desc, picUrl, jumpUrl))
    }

    /**
     * 追加 QQ 音乐歌曲卡片，id 为歌曲标识
     */
    suspend fun qqMusicCardMessage(id: String, title: String, desc: String, picUrl: String) {
        customCardMessage(
            api.getCustomMiniAppArk(
                "1109523715",
                title,
                desc,
                picUrl,
                "pages/index/index?songid=$id",
                "https://y.qq.com/n/ryqq_v2/songDetail/$id",
                "https://miniapp.gtimg.cn/public/appicon/bf7a9c987edbd7f70b6540a8dd6c4a26_200.jpg"
            )
        )
    }

    /**
     * 追加哔哩哔哩视频卡片，id 为视频 BV 号
     */
    suspend fun biliVideoCardMessage(id: String, title: String, desc: String, picUrl: String) {
        customCardMessage(
            api.getCustomMiniAppArk(
                "1109937557",
                title,
                desc,
                picUrl,
                "pages/video/video?bvid=$id",
                "https://www.bilibili.com/video/$id",
                "https://miniapp.gtimg.cn/public/appicon/51f90239b78a2e4994c11215f4c4ba15_200.jpg"
            )
        )
    }
}

/**
 * 复用外层消息链，独立构建静态消息不需要账号
 */
suspend fun SendMessage.Builder.qqNative(
    api: QQNativeBotApi? = null,
    block: suspend QQNativeSendMessageScope.() -> Unit
) = apply {
    val current = adapter("QQNative")
    if (api != null && current != null) {
        require(api.receiveMessage.self.id == current.receiveMessage.self.id) { "不能跨账号构建消息" }
    }
    block.invoke(QQNativeSendMessageScope(this, api ?: current?.qqNative()))
}
