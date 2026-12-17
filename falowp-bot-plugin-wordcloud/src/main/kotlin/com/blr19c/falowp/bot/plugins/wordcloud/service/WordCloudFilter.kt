package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.blr19c.falowp.bot.system.botDisplayName
import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.renderText
import tools.jackson.databind.JsonNode

/**
 * 同一批词云使用同一份过滤配置，下一批生成时重新读取
 */
internal data class WordCloudFilter(
    val keepWords: List<String>,
    val blockWords: List<String>,
    val minLength: Int,
    val ignoreCase: Boolean,
    val ignoreNumbers: Boolean,
    val ignoreNumericTime: Boolean,
    val useHanlpStopWords: Boolean,
    val excludedPos: Set<String>,
    val stopWords: List<String>,
    val linkPrefixes: List<String>,
    val placeholders: List<String>
) {
    companion object {
        /**
         * 默认词表用空白分隔的文本保存，应用配置可用列表整体替换，空列表表示清除
         */
        fun load(): WordCloudFilter {
            val root = config("bot.plugin.wordcloud").toJsonNode()
            val filter = root.path("filter")

            fun JsonNode.words(key: String): List<String> {
                val value = path(key)
                require(value.isString || value.isArray) { "wordcloud.$key 必须为文本或列表" }
                val items = if (value.isString) value.asString().split(Regex("\\s+")) else value.iterator().asSequence().map { it.asString() }.toList()
                return items.map(String::trim).filter(String::isNotEmpty).distinct()
            }

            fun flag(key: String): Boolean {
                val value = filter.path(key)
                require(value.isBoolean) { "wordcloud.filter.$key 必须为布尔值" }
                return value.asBoolean()
            }

            val length = filter.path("minLength")
            require(length.isIntegralNumber && length.canConvertToInt() && length.asInt() in 1..64) {
                "wordcloud.filter.minLength 必须在 1..64 范围内"
            }
            val nickname = botDisplayName()
            val keepWords = root.words("keepWords").map { it.renderText("nickname" to nickname) }
                .filter(String::isNotBlank).distinct()
            return WordCloudFilter(
                keepWords = keepWords,
                blockWords = root.words("blockWords"),
                minLength = length.asInt(),
                ignoreCase = flag("ignoreCase"),
                ignoreNumbers = flag("ignoreNumbers"),
                ignoreNumericTime = flag("ignoreNumericTime"),
                useHanlpStopWords = flag("useHanlpStopWords"),
                excludedPos = filter.words("excludedPos").toSet(),
                stopWords = filter.words("stopWords"),
                linkPrefixes = filter.words("linkPrefixes"),
                placeholders = filter.words("placeholders")
            )
        }
    }
}
