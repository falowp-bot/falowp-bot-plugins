package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.hankcs.hanlp.HanLP
import com.hankcs.hanlp.dictionary.stopword.CoreStopWordDictionary

/**
 * 先识别配置的完整短语，再对其余内容分词。词表只作用于当前词云，不修改 HanLP 全局词典
 */
internal class WordCloudTokenizer(private val filter: WordCloudFilter) {
    private val options = if (filter.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
    private val blocked = filter.blockWords.mapTo(mutableSetOf(), ::key)
    private val stopped = filter.stopWords.mapTo(mutableSetOf(), ::key)
    private val kept = filter.keepWords
        .filter { it.length in 1..64 && it.any(Char::isLetterOrDigit) && it.none(Char::isISOControl) }
        .associateBy(::key)
    private val links = filter.linkPrefixes.pattern { Regex.escape(it) + """[^\s，。！？、；<>]+""" }
    private val placeholders = filter.placeholders.pattern(Regex::escape)
    private val phrases = kept.values.filter { it.codePointCount(0, it.length) > 1 }.pattern { word ->
        val left = if (word.first().isAsciiWord()) "(?<![a-zA-Z0-9_])" else ""
        val right = if (word.last().isAsciiWord()) "(?![a-zA-Z0-9_])" else ""
        left + Regex.escape(word) + right
    }

    fun newCounts(): MutableMap<String, Int> =
        if (filter.ignoreCase) sortedMapOf(String.CASE_INSENSITIVE_ORDER) else mutableMapOf()

    /**
     * 分词钩子可以补充词条，发送前再次应用同一份屏蔽名单
     */
    fun removeBlocked(words: MutableMap<String, Int>) {
        if (blocked.isNotEmpty()) words.keys.removeAll { key(it.trim()) in blocked }
    }

    /**
     * 单字保留词仅在正常分词后生效，避免将“熊猫”拆成“熊”和“猫”
     */
    fun tokens(message: String): List<String> = buildList {
        val plain = links?.replace(message, " ") ?: message
        val text = placeholders?.replace(plain, " ") ?: plain
        var start = 0
        phrases?.findAll(text)?.forEach { match ->
            segment(text.substring(start, match.range.first))
            val key = key(match.value)
            if (key !in blocked) add(kept[key] ?: match.value)
            start = match.range.last + 1
        }
        segment(text.substring(start))
    }

    private fun MutableList<String>.segment(text: String) {
        if (text.isBlank()) return
        for (term in HanLP.segment(text)) {
            val word = term.word.trim()
            if (word.isEmpty() || word.length > 64 || word.any(Char::isISOControl)) continue
            val key = key(word)
            if (key in blocked) continue
            val custom = kept[key]
            if (custom != null) {
                add(custom)
                continue
            }
            if (word.codePointCount(0, word.length) < filter.minLength || key in stopped) continue
            if (filter.useHanlpStopWords && CoreStopWordDictionary.contains(key)) continue
            if (word.all(Char::isDigit)) {
                if (!filter.ignoreNumbers) add(word)
                continue
            }
            if (word.none(Char::isLetter)) continue
            val nature = term.nature
            if (nature != null && filter.excludedPos.any { nature.startsWith(it) }) continue
            if (filter.ignoreNumericTime && nature?.startsWith('t') == true && word.any(Char::isDigit)) continue
            add(word)
        }
    }

    private fun key(word: String): String = if (filter.ignoreCase) word.lowercase() else word

    private fun Char.isAsciiWord(): Boolean = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' || this == '_'

    private fun List<String>.pattern(expression: (String) -> String): Regex? {
        if (isEmpty()) return null
        return sortedByDescending { it.length }.joinToString("|", transform = expression).toRegex(options)
    }
}
