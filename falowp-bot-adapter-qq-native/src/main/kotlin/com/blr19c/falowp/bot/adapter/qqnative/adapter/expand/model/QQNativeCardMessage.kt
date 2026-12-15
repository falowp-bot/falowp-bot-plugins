package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

import com.blr19c.falowp.bot.system.api.SendMessage
import tools.jackson.databind.JsonNode

/**
 * 可直接发送的 Ark 卡片，协议内容在模块内保存
 */
class QQNativeCardMessage(json: JsonNode) : SendMessage {
    /**
     * 供发送使用的卡片协议副本
     */
    internal val json: JsonNode = json.deepCopy()

    /**
     * Ark 卡片应用标识
     */
    val app: String = json.path("app").asString("")

    /**
     * 会话列表显示的卡片提示文本，接口未返回时为空
     */
    @Suppress("unused")
    val prompt: String? = json.get("prompt")?.asString()

    /**
     * 卡片标题，接口未返回时为空
     */
    val title: String? = detail()?.get("title")?.asString()

    /**
     * 卡片摘要，接口未返回时为空
     */
    val description: String? = detail()?.get("desc")?.asString()

    /**
     * 卡片预览图地址，接口未返回时为空
     */
    val preview: String? = detail()?.get("preview")?.asString()

    /**
     * 卡片跳转地址，接口未返回时为空
     */
    val url: String? = detail()?.get("jumpUrl")?.asString() ?: detail()?.get("qqdocurl")?.asString()

    init {
        require(json.isObject && app.isNotBlank()) { "分享卡片缺少 app" }
    }

    private fun detail(): JsonNode? = json.path("meta").firstOrNull { it.isObject }
}
