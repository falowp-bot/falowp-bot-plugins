package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.hankcs.hanlp.HanLP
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

    private val punctuation = Regex("[\\pP\\p{Punct}]")


    /**
     * 在固定消息快照内统计词频，达到资源上限时标记结果不完整
     */
    suspend fun count(
        session: WordCloudSession,
        day: LocalDate,
        maxMessages: Int,
        maxCharacters: Int,
        maxWords: Int
    ): Result {
        val counts = mutableMapOf<String, Int>()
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
                for (term in HanLP.segment(text)) {
                    val word = term.word.replace(punctuation, "").trim()
                    if (word.isEmpty() || word.length > 64 || word.any(Char::isISOControl)) continue
                    if (counts.containsKey(word) || counts.size < maxWords) {
                        counts[word] = (counts[word] ?: 0) + 1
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
