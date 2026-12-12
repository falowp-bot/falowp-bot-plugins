package com.blr19c.falowp.bot.plugins.leisure.idle

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.*

/**
 * 使用同一天生成日历和倒计时文案
 */
internal fun idleMessage(today: LocalDate, nickname: String, calendar: HolidayCalendar): String {
    val lines = mutableListOf(
        "【${nickname}摸鱼办】提醒您：",
        "今天是${today.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日，EEEE", Locale.CHINA))}。",
        "摸鱼人！即使今天是今年第${today.dayOfYear}天，也一定不要忘记摸鱼哦！" +
                "有事没事起身去茶水间，去厕所，去廊道走走，别总在工位上坐着，钱是老板的，但健康是自己的。",
        "离【月底发工资】：${countdown(ChronoUnit.DAYS.between(today, today.withDayOfMonth(today.lengthOfMonth())))}"
    )
    for (day in listOf(5, 10, 15, 20, 25)) {
        lines.add("离【${day.toString().padStart(2, '0')}号发工资】：${countdown(daysToPayday(today, day))}")
    }
    val rest = calendar.nextRest(today)
    if (rest != null) {
        lines.add("距离【下次休息】：${countdown(ChronoUnit.DAYS.between(today, rest))}")
    }
    for (holiday in calendar.upcoming(today)) {
        if (today >= holiday.start) {
            lines.add("【${holiday.name}】正在放假-共${holiday.days}天")
        } else {
            val distance = ChronoUnit.DAYS.between(today, holiday.start)
            lines.add("距离【${holiday.name}】还有: ${distance}天-共${holiday.days}天")
        }
    }
    return lines.joinToString("\n")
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
    return if (days == 0L) "就在今天！" else "${days}天"
}
