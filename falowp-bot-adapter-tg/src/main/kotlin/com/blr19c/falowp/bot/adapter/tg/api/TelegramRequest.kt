package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.api.SendMessage
import java.net.URI

/**
 * 已校验的单次发送请求。目标在执行时绑定，不在消息内容中保存令牌或客户端
 */
internal class TelegramRequest(
    val method: String,
    val fields: Map<String, Any?>,
    val files: Map<String, TelegramUpload> = emptyMap()
) : SendMessage {
    init {
        require(files.values.sumOf { it.bytes.size.toLong() } <= UPLOAD_LIMIT) { "单次请求的附件总量超过 50 MiB" }
    }

    fun keyboard(keyboard: TelegramKeyboard): TelegramRequest {
        require(method !in setOf("sendMediaGroup", "forwardMessage") && fields["reply_markup"] == null) {
            "当前消息不支持附加键盘或已设置键盘"
        }
        return TelegramRequest(method, fields + ("reply_markup" to keyboard.parameters()), files)
    }

    suspend fun execute(client: TelegramClient, target: TelegramTarget) = client.call(
        method, (if (method == "forwardMessage") target.copy(replyTo = null) else target).parameters() + fields, files
    )

    suspend fun single(client: TelegramClient, target: TelegramTarget) = TelegramMessage(execute(client, target))
}

/**
 * 文件 ID 与网络地址分开校验，附件引用只允许由相册编码器生成
 */
internal fun checkSource(source: String, allowUrl: Boolean = true) {
    if (source.matches(FILE_ID)) return
    val uri = runCatching { URI(source) }.getOrNull()
    require(allowUrl && uri?.scheme?.lowercase() in setOf("https", "http") && uri?.host != null && uri.userInfo == null) {
        "请使用有效的 Telegram 文件 ID 或受支持的网络地址"
    }
}

private val FILE_ID = Regex("[A-Za-z0-9_-]+")

private fun String.splitsSurrogate(index: Int): Boolean {
    return index in 1..<length && this[index - 1].isHighSurrogate() && this[index].isLowSurrogate()
}

internal fun textRequest(
    text: String, entities: List<Map<String, Any>> = emptyList(), format: TelegramFormat? = null
): TelegramRequest {
    require(text.isNotBlank()) { "Telegram 文本不能为空" }
    text.checkLength(TEXT_LIMIT, "文本")
    require(format == null || entities.isEmpty()) { "解析模式和文本实体不可同时使用" }
    for (entity in entities) {
        val start = (entity["offset"] as? Number)?.toLong() ?: -1
        val length = (entity["length"] as? Number)?.toLong() ?: 0
        require((entity["type"] as? String)?.isNotBlank() == true) { "缺少文本实体类型" }
        require(start in 0L..<text.length.toLong() && length in 1..(text.length - start)) { "文本实体范围无效" }
        require(!text.splitsSurrogate(start.toInt()) && !text.splitsSurrogate((start + length).toInt())) {
            "文本实体边界不能拆分 UTF-16 代理对"
        }
    }
    return TelegramRequest("sendMessage", mapOf(
        "text" to text, "entities" to entities.ifEmpty { null }, "parse_mode" to format?.value
    ))
}
