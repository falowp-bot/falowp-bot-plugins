package com.blr19c.falowp.bot.plugins.wordcloud.service

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.LocalDate

/**
 * 按页统计词频，限制消息数量、总字符量和不同词语数量
 */
internal class WordCloudStatistics(private val store: WordCloudStore) {

    /**
     * 词频及是否因资源限制截取了部分消息或词语
     */
    data class Result(val words: Map<String, Int>, val limited: Boolean)

    /**
     * 在固定消息快照内统计词频，达到资源上限时标记结果不完整
     */
    suspend fun count(
        session: WordCloudSession,
        day: LocalDate,
        maxMessages: Int,
        maxCharacters: Int,
        maxWords: Int,
        tokenizer: WordCloudTokenizer
    ): Result {
        val counts = tokenizer.newCounts()
        val upper = store.upperBound(session, day)
        var cursor = 0L
        var messages = 0
        var characters = 0
        var limited = false
        while (messages < maxMessages && characters < maxCharacters) {
            currentCoroutineContext().ensureActive()
            val page = store.page(session, day, cursor, upper, minOf(250, maxMessages - messages))
            if (page.isEmpty()) break
            for ((val id, val body = text) in page) {
                currentCoroutineContext().ensureActive()
                val text = body.take(maxCharacters - characters)
                if (text.length < body.length) limited = true
                characters += text.length
                messages++
                for (word in tokenizer.tokens(text)) {
                    val count = counts[word]
                    if (count != null || counts.size < maxWords) {
                        counts[word] = (count ?: 0) + 1
                    } else {
                        limited = true
                    }
                }
                cursor = id
                if (characters >= maxCharacters) break
            }
        }
        if (cursor < upper) limited = true
        return Result(counts, limited)
    }
}
