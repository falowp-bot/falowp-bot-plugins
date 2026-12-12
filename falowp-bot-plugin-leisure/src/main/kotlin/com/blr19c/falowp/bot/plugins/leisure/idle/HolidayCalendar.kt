package com.blr19c.falowp.bot.plugins.leisure.idle

import com.blr19c.falowp.bot.system.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 公告中的节假日及补班安排
 */
internal data class HolidayDay(val date: LocalDate, val name: String, val offDay: Boolean)

/**
 * 连续休息的节假日期间，起止日期均包含当天
 */
internal data class HolidayPeriod(val name: String, val start: LocalDate, val end: LocalDate) {

    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1
}

/**
 * 按年度公告和周末规则计算休息安排
 */
internal class HolidayCalendar(private val years: Set<Int>, days: List<HolidayDay>) {

    private val days = days.associateBy { it.date }

    /**
     * 公告中的补班和放假优先于周末规则，年度数据缺失时返回 null
     */
    fun isRest(date: LocalDate): Boolean? {
        days[date]?.let { return it.offDay }
        if (date.year !in years) return null
        return date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
    }

    /**
     * 查找包括今天在内的最近休息日，遇到未知年度时停止推算
     */
    fun nextRest(today: LocalDate): LocalDate? {
        for (offset in 0L..366L) {
            val date = today.plusDays(offset)
            when (isRest(date)) {
                true -> return date
                null -> return null
                false -> Unit
            }
        }
        return null
    }

    /**
     * 将放假日期及相邻周末合并为连续假期，保留进行中的假期
     */
    fun upcoming(today: LocalDate, limit: Int = 2): List<HolidayPeriod> {
        val periods = linkedMapOf<LocalDate, HolidayPeriod>()
        for (day in days.values.filter { it.offDay }.sortedBy { it.date }) {
            var start = day.date
            var end = day.date
            while (isRest(start.minusDays(1)) == true) start = start.minusDays(1)
            while (isRest(end.plusDays(1)) == true) end = end.plusDays(1)
            if (end < today) continue
            // 边界年度缺失时无法确定假期总天数
            if (isRest(start.minusDays(1)) == null || isRest(end.plusDays(1)) == null) continue
            val previous = periods[start]
            val names = previous?.name?.split("、").orEmpty() + day.name
            periods[start] = HolidayPeriod(names.distinct().joinToString("、"), start, end)
        }
        return periods.values.sortedBy { it.start }.take(limit)
    }
}

/**
 * 解析 holiday-cn 年度JSON，校验年份、公告和日期字段
 */
internal fun parseHolidayYear(text: String, year: Int): List<HolidayDay> {
    require(text.length <= 1_000_000) { "节假日响应过大" }
    val root = Json.objectMapper().readTree(text)
    require(root.path("year").isIntegralNumber && root.path("year").intValue() == year) { "节假日年份不匹配" }
    require(root.path("papers").isArray && !root.path("papers").isEmpty) { "节假日公告尚未发布" }
    val entries = root.path("days")
    require(entries.isArray && !entries.isEmpty && entries.size() <= 400) { "节假日数据缺失或过多" }
    val days = (0 until entries.size()).map { index ->
        val entry = entries[index]
        require(entry.path("date").isString && entry.path("name").isString && entry.path("isOffDay").isBoolean) {
            "节假日字段格式错误"
        }
        val date = LocalDate.parse(entry.path("date").stringValue())
        val name = entry.path("name").stringValue().trim()
        require(name.isNotEmpty() && name.length <= 100) { "节假日名称无效" }
        require(date.year == year || (date.year == year - 1 && date.monthValue == 12)) { "节假日日期超出公告年度" }
        HolidayDay(date, name, entry.path("isOffDay").booleanValue())
    }
    require(days.map { it.date }.distinct().size == days.size) { "节假日日期重复" }
    return days
}
