package com.blr19c.falowp.bot.plugins.leisure.idle

import com.blr19c.falowp.bot.system.TextTemplates
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * 图文推送共用的固定发薪日，月末单独计算
 */
internal val paydayNumbers = listOf(5, 10, 15, 20, 25)

private val messages = TextTemplates("bot.plugin.leisure.idle.messages")
private val dateFormat = DateTimeFormatter.ofPattern("yyyy年MM月dd日，EEEE", Locale.CHINA)

/**
 * 使用同一天生成日历和倒计时文案
 */
internal fun idleMessage(today: LocalDate, calendar: HolidayCalendar): String {
    val lines = mutableListOf(
        messages("intro", "date" to dateFormat.format(today), "day" to today.dayOfYear),
        messages("monthEnd", "countdown" to countdown(daysToPayday(today, 31)))
    )
    for (day in paydayNumbers) {
        val remaining = countdown(daysToPayday(today, day))
        lines.add(messages("payday", "day" to day.toString().padStart(2, '0'), "countdown" to remaining))
    }
    calendar.nextRest(today)?.let { rest ->
        lines.add(messages("rest", "countdown" to countdown(ChronoUnit.DAYS.between(today, rest))))
    }
    for (holiday in calendar.upcoming(today)) {
        val days = ChronoUnit.DAYS.between(today, holiday.start)
        val key = if (days <= 0) "holiday" else "upcoming"
        lines.add(messages(key, "name" to holiday.name, "days" to days.coerceAtLeast(0), "length" to holiday.days))
    }
    return lines.filter(String::isNotBlank).joinToString("\n")
}

/**
 * 计算下一次发薪日，超过当月天数时取月末
 */
internal fun daysToPayday(today: LocalDate, day: Int): Long {
    require(day in 1..31) { "发薪日必须在1到31之间" }
    var payday = today.withDayOfMonth(minOf(day, today.lengthOfMonth()))
    if (payday < today) {
        val nextMonth = today.plusMonths(1)
        payday = nextMonth.withDayOfMonth(minOf(day, nextMonth.lengthOfMonth()))
    }
    return ChronoUnit.DAYS.between(today, payday)
}

/**
 * 格式化包含当天的倒计时
 */
private fun countdown(days: Long): String {
    return messages(if (days == 0L) "today" else "days", "days" to days)
}
