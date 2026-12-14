@file:Suppress("unused")

package com.blr19c.falowp.bot.adapter.tg.api

import tools.jackson.databind.JsonNode

/**
 * 机器人菜单命令，名称不包含斜杠
 */
data class TelegramCommand(val command: String, val description: String) {
    init {
        require(command.matches(Regex("[a-z0-9_]{1,32}"))) { "命令名称无效" }
        require(description.isNotBlank() && description.length <= 256) { "命令描述长度无效" }
    }
}

/**
 * 查询指定语言的默认菜单
 */
suspend fun TelegramClient.getMyCommands(language: String? = null): List<TelegramCommand> {
    return call("getMyCommands", mapOf("language_code" to language)).values().map { it.decode<TelegramCommand>() }
}

/**
 * 更新指定语言的默认菜单，空列表清除对应菜单
 */
suspend fun TelegramClient.setMyCommands(commands: List<TelegramCommand>, language: String? = null): Boolean {
    require(commands.size <= 100 && commands.distinctBy { it.command }.size == commands.size) { "命令数量超限或名称重复" }
    val parameters = mapOf("language_code" to language)
    if (commands.isEmpty()) return call("deleteMyCommands", parameters).asBoolean()
    return call("setMyCommands", parameters + ("commands" to commands)).asBoolean()
}

/**
 * 回答内联查询，结果按 InlineQueryResult 结构提供，默认仅当前用户可见
 */
suspend fun TelegramClient.answerInlineQuery(
    id: String,
    results: List<Map<String, Any>>,
    nextOffset: String = "",
    cacheSeconds: Int = 0,
    personal: Boolean = true
): Boolean {
    require(results.size <= 50 && nextOffset.encodeToByteArray().size <= 64 && cacheSeconds >= 0)
    val parameters = mapOf(
        "inline_query_id" to id, "results" to results, "next_offset" to nextOffset,
        "cache_time" to cacheSeconds, "is_personal" to personal
    )
    return call("answerInlineQuery", parameters).asBoolean()
}

/**
 * 发送普通投票
 */
suspend fun TelegramClient.sendPoll(
    target: TelegramTarget,
    question: String,
    options: List<String>,
    anonymous: Boolean = true,
    multiple: Boolean = false
): TelegramMessage {
    return pollRequest(question, options, anonymous, multiple).single(this, target)
}

internal fun pollRequest(question: String, options: List<String>, anonymous: Boolean, multiple: Boolean): TelegramRequest {
    require(question.isNotBlank() && question.length <= 300) { "投票问题长度无效" }
    require(options.size in 1..12 && options.all { it.isNotBlank() && it.length <= 100 }) { "投票选项无效" }
    val parameters = mapOf(
        "question" to question, "options" to options.map { mapOf("text" to it) },
        "is_anonymous" to anonymous, "allows_multiple_answers" to multiple
    )
    return TelegramRequest("sendPoll", parameters)
}

/**
 * 结束机器人发起的投票并返回最终结果
 */
suspend fun TelegramClient.stopPoll(chatId: Long, messageId: Long): JsonNode {
    return call("stopPoll", mapOf("chat_id" to chatId, "message_id" to messageId))
}

/**
 * 设置普通表情回应，传入 null 清除回应
 */
suspend fun TelegramClient.setMessageReaction(chatId: Long, messageId: Long, emoji: String?): Boolean {
    val reactions = listOfNotNull(emoji?.let { mapOf("type" to "emoji", "emoji" to it) })
    val parameters = mapOf("chat_id" to chatId, "message_id" to messageId, "reaction" to reactions)
    return call("setMessageReaction", parameters).asBoolean()
}

/**
 * 更新消息下方的按钮，空列表移除按钮
 */
suspend fun TelegramClient.editMessageButtons(
    chatId: Long, messageId: Long, buttons: List<List<TelegramButton>>
): TelegramMessage {
    val parameters = mapOf("chat_id" to chatId, "message_id" to messageId, "reply_markup" to buttons.keyboard())
    return TelegramMessage(call("editMessageReplyMarkup", parameters))
}

internal fun List<List<TelegramButton>>.keyboard() = mapOf("inline_keyboard" to map { row ->
    require(row.isNotEmpty()) { "Telegram 按钮行不能为空" }
    row.map(TelegramButton::parameters)
})
