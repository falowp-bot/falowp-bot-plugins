package com.blr19c.falowp.bot.plugins.bili.plugin

import com.blr19c.falowp.bot.system.config

/**
 * 插件业务配置,与独立API客户端配置分离
 */
internal class BiliPluginConfig(
    val enabled: Boolean,
    val databaseName: String?,
    val sessionId: String,
    val dynamicEnabled: Boolean,
    val liveEnabled: Boolean,
    val summaryEnabled: Boolean,
    val cardEnabled: Boolean,
    val pollSeconds: Long,
    val deliverySeconds: Long,
    val maxPages: Int,
    val maxAttempts: Int,
    val maxPending: Int,
    val retentionDays: Long,
    val uploadDirectory: String?,
) {
    val subscriptionsEnabled: Boolean get() = dynamicEnabled || liveEnabled

    companion object {
        fun load(): BiliPluginConfig {
            val node = config("bot.plugin.bili").toJsonNode()
            fun flag(name: String, default: Boolean): Boolean {
                val value = node.get(name) ?: return default
                require(value.isBoolean) { "bili.$name 必须为布尔值" }
                return value.asBoolean()
            }

            fun number(name: String, default: Long, range: LongRange): Long {
                val value = node.get(name) ?: return default
                require(value.isIntegralNumber && value.canConvertToLong() && value.asLong() in range) { "bili.$name 数值无效" }
                return value.asLong()
            }

            fun name(key: String): String? {
                val value = node.get(key) ?: return null
                require(value.isString && value.asString().isNotBlank()) { "bili.$key 不能为空" }
                return value.asString()
            }

            return BiliPluginConfig(
                flag("enabled", true),
                name("databaseName"),
                name("sessionId") ?: "plugin",
                flag("dynamicEnabled", true),
                flag("liveEnabled", true),
                flag("summaryEnabled", true),
                flag("cardEnabled", true),
                number("pollSeconds", 60, 15L..3600),
                number("deliverySeconds", 15, 5L..3600),
                number("maxPages", 5, 1L..100).toInt(),
                number("maxAttempts", 5, 1L..20).toInt(),
                number("maxPending", 10000, 1L..100000).toInt(),
                number("retentionDays", 30, 1L..365),
                name("uploadDirectory")
            )
        }
    }
}
