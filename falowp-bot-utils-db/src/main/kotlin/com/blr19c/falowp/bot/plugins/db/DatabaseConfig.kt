package com.blr19c.falowp.bot.plugins.db

/**
 * 数据源配置，不生成包含凭证的toString
 */
internal class DatabaseConfig(
    val name: String,
    val url: String,
    val driver: String,
    val username: String,
    val password: String,
    val primary: Boolean,
    val maximumPoolSize: Int,
    val minimumIdle: Int,
    val connectionTimeout: Long,
    val validationTimeout: Long,
    val idleTimeout: Long,
    val maxLifetime: Long,
) {
    companion object {

        /**
         * 解析并校验全部数据源，在创建连接池前检查重复名称和主数据源
         */
        fun parse(entries: List<Map<String, Any?>>): List<DatabaseConfig> {
            val names = mutableSetOf<String>()
            val configs = entries.flatMap { entry ->
                entry.map { [name, value] ->
                    require(name.isNotBlank()) { "数据源名称不能为空" }
                    require(names.add(name)) { "数据源名称重复:$name" }
                    val values = value as? Map<*, *> ?: throw IllegalArgumentException("数据源$name 的配置必须是对象")
                    fun string(key: String, default: String? = null): String {
                        val result = values[key] ?: default ?: throw IllegalArgumentException("数据源$name 缺少配置:$key")
                        return result as? String ?: throw IllegalArgumentException("数据源$name 的$key 必须是字符串")
                    }
                    val primary = when (val flag = values["primary"]) {
                        null -> false
                        is Boolean -> flag
                        is String -> flag.toBooleanStrictOrNull() ?: throw IllegalArgumentException("数据源$name 的primary必须为true或false")
                        else -> throw IllegalArgumentException("数据源$name 的primary必须为布尔值")
                    }
                    val pool = values["pool"]?.let {
                        it as? Map<*, *> ?: throw IllegalArgumentException("数据源$name 的pool必须是对象")
                    }.orEmpty()
                    fun number(key: String, default: Long): Long {
                        val valueText = pool[key]?.toString() ?: return default
                        return valueText.toLongOrNull() ?: throw IllegalArgumentException("数据源$name 的pool.$key 必须是整数")
                    }
                    val maximum = number("maximumPoolSize", 10)
                    val minimum = number("minimumIdle", 1)
                    val connection = number("connectionTimeout", 30000)
                    val validation = number("validationTimeout", minOf(5000, connection))
                    val idle = number("idleTimeout", 600000)
                    val lifetime = number("maxLifetime", 1800000)
                    require(maximum in 1..Int.MAX_VALUE.toLong()) { "数据源$name 的maximumPoolSize必须为正整数" }
                    require(minimum in 0..maximum) { "数据源$name 的minimumIdle必须在0到maximumPoolSize之间" }
                    require(connection >= 250) { "数据源$name 的connectionTimeout不能小于250毫秒" }
                    require(validation in 250..connection) { "数据源$name 的validationTimeout必须在250到connectionTimeout毫秒之间" }
                    require(idle == 0L || idle >= 10000) { "数据源$name 的idleTimeout必须为0或至少10000毫秒" }
                    require(lifetime == 0L || lifetime >= 30000) { "数据源$name 的maxLifetime必须为0或至少30000毫秒" }
                    val url = string("url")
                    val driver = string("driver")
                    require(url.startsWith("jdbc:")) { "数据源$name 的url必须是JDBC地址" }
                    require(driver.isNotBlank()) { "数据源$name 的driver不能为空" }
                    DatabaseConfig(name, url, driver, string("username", ""), string("password", ""), primary,
                        maximum.toInt(), minimum.toInt(), connection, validation, idle, lifetime)
                }
            }
            require(configs.isNotEmpty()) { "至少需要配置一个数据源" }
            require(configs.count { it.primary } <= 1) { "只能指定一个主数据源" }
            require(configs.size == 1 || configs.any { it.primary }) { "多个数据源必须指定一个主数据源" }
            return configs
        }
    }
}
