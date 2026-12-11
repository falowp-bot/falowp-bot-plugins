package com.blr19c.falowp.bot.plugins.repeat.service

import com.blr19c.falowp.bot.system.pluginConfigProperty

/**
 * 复读触发条件及资源限制，每次启用插件时读取
 */
internal class RepeatSettings {

    val threshold = integer("threshold", 2, 2..10)
    val distinctUsers = boolean("distinctUsers", false)
    val privateEnabled = boolean("privateEnabled", true)
    val nudgeEnabled = boolean("nudgeEnabled", true)
    val expirySeconds = integer("expirySeconds", 120, 1..3600)
    val historyCapacity = integer("historyCapacity", 2000, 16..10000)
    val pendingCapacity = integer("pendingCapacity", 128, 16..1000)

    /**
     * 读取限定范围内的整数配置
     */
    private fun integer(key: String, fallback: Int, range: IntRange): Int {
        val value = pluginConfigProperty(key) { fallback.toString() }.toInt()
        require(value in range) { "复读配置越界:$key" }
        return value
    }

    /**
     * 读取布尔配置，拒绝拼写错误
     */
    private fun boolean(key: String, fallback: Boolean): Boolean {
        return pluginConfigProperty(key) { fallback.toString() }.toBooleanStrict()
    }
}
