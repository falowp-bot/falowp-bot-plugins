package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.blr19c.falowp.bot.system.pluginConfigProperty

/**
 * 词云资源限制，每次启用插件时读取一次
 */
internal class WordCloudSettings {

    val queueCapacity = integer("queueCapacity", 2000, 100..10000)
    val retentionDays = integer("retentionDays", 7, 1..365)
    val maxMessageChars = integer("maxMessageChars", 4000, 100..16000)
    val maxMessages = integer("maxMessages", 20000, 100..100000)
    val maxTotalChars = integer("maxTotalChars", 2000000, 10000..10000000)
    val maxVocabulary = integer("maxVocabulary", 20000, 150..50000)

    /**
     * 读取并校验配置范围，避免错误配置使资源限制失效
     */
    private fun integer(key: String, fallback: Int, range: IntRange): Int {
        val value = pluginConfigProperty(key) { fallback.toString() }.toInt()
        require(value in range) { "词云配置越界:$key" }
        return value
    }
}
