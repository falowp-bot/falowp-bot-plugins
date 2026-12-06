package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 精华消息的内容片段
 */
data class QQNativeEssenceContent(
    /**
     * QQ 原生精华消息片段类型
     */
    @field:JsonProperty("msg_type")
    val type: Int,

    /**
     * 文本片段内容，接口未返回时为空
     */
    val text: String? = null,

    /**
     * 图片片段地址，接口未返回时为空
     */
    @field:JsonProperty("image_url")
    val imageUrl: String? = null
)
