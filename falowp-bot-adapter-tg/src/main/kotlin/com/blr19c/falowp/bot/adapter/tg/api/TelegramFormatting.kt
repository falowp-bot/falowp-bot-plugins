package com.blr19c.falowp.bot.adapter.tg.api

import com.blr19c.falowp.bot.system.api.SendMessage
import com.fasterxml.jackson.annotation.JsonValue

/**
 * Telegram 文本解析模式
 */
enum class TelegramFormat(@get:JsonValue val value: String) {
    HTML("HTML"), MARKDOWN_V2("MarkdownV2")
}

/**
 * 动画骰子及互动表情
 */
@Suppress("unused")
enum class TelegramDice(@get:JsonValue val emoji: String) {
    DICE("🎲"), DART("🎯"), BASKETBALL("🏀"), FOOTBALL("⚽"), BOWLING("🎳"), SLOT("🎰")
}

/**
 * 普通回复键盘、行内按钮和收起键盘
 */
sealed class TelegramKeyboard : SendMessage {
    internal abstract fun parameters(): Map<String, Any>

    class Inline(val rows: List<List<TelegramButton>>) : TelegramKeyboard() {
        override fun parameters(): Map<String, Any> {
            require(rows.isNotEmpty()) { "行内键盘不能为空" }
            return rows.keyboard()
        }
    }

    class Reply(
        val rows: List<List<String>>,
        val resize: Boolean = true,
        val oneTime: Boolean = false
    ) : TelegramKeyboard() {
        override fun parameters(): Map<String, Any> {
            require(rows.isNotEmpty() && rows.all { row -> row.isNotEmpty() && row.none { it.isBlank() } }) {
                "回复键盘行和按钮不能为空"
            }
            return mapOf(
                "keyboard" to rows.map { row -> row.map { mapOf("text" to it) } },
                "resize_keyboard" to resize, "one_time_keyboard" to oneTime
            )
        }
    }

    object Remove : TelegramKeyboard() {
        override fun parameters(): Map<String, Any> = mapOf("remove_keyboard" to true)
    }
}

internal const val TEXT_LIMIT = 4096
internal const val CAPTION_LIMIT = 1024
internal const val PHOTO_LIMIT = 10 * 1024 * 1024
internal const val UPLOAD_LIMIT = 50 * 1024 * 1024

internal fun String.checkLength(limit: Int, label: String) {
    require(length <= limit || codePointCount(0, length) <= limit) { "$label 不能超过 $limit 个字符" }
}
