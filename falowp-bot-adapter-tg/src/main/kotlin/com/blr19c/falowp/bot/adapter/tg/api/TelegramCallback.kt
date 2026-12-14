package com.blr19c.falowp.bot.adapter.tg.api

import java.net.URI

/**
 * 行内按钮，回调数据和链接二选一
 */
data class TelegramButton(val text: String, val data: String? = null, val url: String? = null) {
    init {
        require(text.isNotBlank() && (data == null) != (url == null)) { "按钮必须指定标题及一种操作" }
        if (data != null) require(data.encodeToByteArray().size in 1..64) { "回调数据长度必须为 1 至 64 字节" }
        if (url != null) {
            val uri = runCatching { URI(url) }.getOrNull()
            require(uri?.scheme in setOf("https", "http", "tg") && uri?.host != null && uri.userInfo == null) {
                "按钮链接无效"
            }
        }
    }

    internal fun parameters() = if (url != null) mapOf("text" to text, "url" to url)
    else mapOf("text" to text, "callback_data" to data)
}

/**
 * 结束按钮的等待状态，可选提示文本或弹窗
 */
suspend fun TelegramClient.answerCallbackQuery(id: String, text: String? = null, alert: Boolean = false): Boolean {
    require((text?.length ?: 0) <= 200) { "按钮提示过长" }
    val parameters = mapOf("callback_query_id" to id, "text" to text, "show_alert" to alert)
    return call("answerCallbackQuery", parameters).asBoolean()
}
