package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import java.security.MessageDigest
import java.time.LocalDate
import java.util.HexFormat

/**
 * 词云会话标识
 *
 * @param adapter 适配器运行标识
 * @param bot 机器人账号
 * @param source 群聊或私聊来源标识
 * @param type 会话类型
 */
internal data class WordCloudSession(
    val adapter: String,
    val bot: String,
    val source: String,
    val type: SourceTypeEnum
) {
    val key: String = digest(listOf(adapter, bot, source, type.name).joinToString("") { "${it.length}:$it" })
}

/**
 * 待保存的用户消息，日期在收到消息时确定
 *
 * @param session 所属会话
 * @param date 接收日期
 * @param key 会话与消息标识生成的去重键
 * @param text 经过长度限制的消息文本
 */
internal data class WordCloudRecord(
    val session: WordCloudSession,
    val date: LocalDate,
    val key: String,
    val text: String
)

/**
 * 分页读取的消息文本
 *
 * @param id 下一页使用的游标
 * @param text 消息文本
 */
internal data class WordCloudRow(val id: Long, val text: String)

/**
 * 生成固定长度的会话或消息键，避免数据库索引包含长文本
 */
internal fun digest(value: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return HexFormat.of().formatHex(bytes)
}
