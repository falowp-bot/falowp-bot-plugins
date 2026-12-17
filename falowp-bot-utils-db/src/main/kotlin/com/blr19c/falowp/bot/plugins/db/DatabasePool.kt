package com.blr19c.falowp.bot.plugins.db

import com.blr19c.falowp.bot.system.systemZoneOffset
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection

/**
 * 驱动会在创建物理连接时记录 JVM 时区。偏移量变化后，空闲连接立即淘汰，
 * 正在执行事务的连接归还后再关闭，已发布的数据库引用保持有效
 */
internal class DatabasePool(config: HikariConfig) : HikariDataSource(config) {
    private val embedded = jdbcUrl.startsWith("jdbc:h2:") || jdbcUrl.startsWith("jdbc:sqlite:")

    @Volatile
    private var offset = systemZoneOffset()

    override fun getConnection(): Connection {
        if (offset != systemZoneOffset()) refreshOffset()
        val connection = super.getConnection()
        if (jdbcUrl.startsWith("jdbc:h2:")) {
            try {
                val zone = offset.id.replace("Z", "+00:00")
                connection.createStatement().use { it.execute("SET TIME ZONE '$zone'") }
            } catch (ex: Exception) {
                connection.close()
                throw ex
            }
        }
        return connection
    }

    @Synchronized
    private fun refreshOffset() {
        val current = systemZoneOffset()
        if (offset == current) return
        //内存数据库关闭最后一条连接时可能丢失数据
        if (!embedded) hikariPoolMXBean.softEvictConnections()
        offset = current
    }
}

/**
 * 连接时区与会话时区必须一致，避免驱动对时间戳重复换算
 */
internal fun HikariConfig.configureUrl(url: String) {
    if (!url.startsWith("jdbc:mariadb:") && !url.startsWith("jdbc:mysql:")) {
        jdbcUrl = url
        return
    }
    val options = url.substringAfter('?', "").split('&').filter { option ->
        option.isNotEmpty() && option.substringBefore('=').lowercase() !in timeZoneOptions
    }
    jdbcUrl = url.substringBefore('?') + if (options.isEmpty()) "" else options.joinToString("&", "?")
    addDataSourceProperty("connectionTimeZone", "LOCAL")
    addDataSourceProperty("forceConnectionTimeZoneToSession", "true")
    addDataSourceProperty("preserveInstants", "true")
}

private val timeZoneOptions = setOf(
    "timezone", "servertimezone", "connectiontimezone", "forceconnectiontimezonetosession", "preserveinstants"
)
