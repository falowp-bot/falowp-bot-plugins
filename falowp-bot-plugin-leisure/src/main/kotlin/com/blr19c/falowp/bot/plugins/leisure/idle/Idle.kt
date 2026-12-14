package com.blr19c.falowp.bot.plugins.leisure.idle

import com.blr19c.falowp.bot.plugins.leisure.push.sendConfiguredGroups
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.task.cronScheduling
import com.blr19c.falowp.bot.system.pluginConfig
import com.blr19c.falowp.bot.system.pluginConfigProperty
import com.blr19c.falowp.bot.system.systemConfigProperty
import com.blr19c.falowp.bot.system.web.webclient
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import java.net.URI
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException

/**
 * 每天推送日期、发薪倒计时及中国大陆节假日安排
 */
@Plugin(name = "摸鱼", tag = "聊天", desc = "每天上午推送发薪日和假期倒计时")
class Idle : Log, HelpProvider {
    override val help = help(accent = 0x087E77) {
        hero("摸鱼提醒", "每天 10:00 · 群聊推送")
        grid {
            card("发薪倒计时") { text("按月末和常见发薪日，分别计算还要等几天。") }
            card("休息日预告") { text("结合节假日和调休安排，列出下一次休息日和近期假期。") }
        }
        note("自动发送，无需输入指令。未指定推送群时，发送到机器人加入的全部群。")
    }

    private val idle = cronScheduling("0 0 10 * * ?") {
        val zone = ZoneOffset.of(systemConfigProperty("zoneOffset") { "+8" })
        val today = LocalDate.now(zone)
        val source = pluginConfigProperty("holidayUrl") {
            "https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json"
        }
        val years = mutableSetOf<Int>()
        val days = mutableListOf<HolidayDay>()
        for (year in today.year - 1..today.year + 1) {
            try {
                val url = holidayUrl(source, year)
                val response = webclient().get(url) {
                    timeout { requestTimeoutMillis = 10_000 }
                }
                check(response.status.value == 200) { "节假日接口返回HTTP ${response.status.value}" }
                days.addAll(parseHolidayYear(response.bodyAsText(), year))
                years.add(year)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                log().warn("摸鱼日历加载${year}年节假日失败：${ex.javaClass.simpleName}")
            }
        }
        val calendar = HolidayCalendar(years, days)
        val message = idleMessage(today, systemConfigProperty("nickname"), calendar)
        sendConfiguredGroups(SendMessage.builder(message).build(), pluginConfig("groups").toJsonNode())
    }

    init {
        idle.register()
    }
}

/**
 * 替换年度占位符并校验数据源地址
 */
internal fun holidayUrl(template: String, year: Int): String {
    require("{year}" in template) { "节假日地址必须包含{year}" }
    val url = template.replace("{year}", year.toString())
    val uri = URI(url)
    require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank()) { "节假日地址必须是HTTP或HTTPS地址" }
    return url
}
