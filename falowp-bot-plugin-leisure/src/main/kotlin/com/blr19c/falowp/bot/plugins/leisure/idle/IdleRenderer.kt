package com.blr19c.falowp.bot.plugins.leisure.idle

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import com.blr19c.falowp.bot.system.TextTemplates
import java.awt.Color
import java.awt.Font
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit.DAYS
import java.util.Locale

/**
 * 摸鱼日历。插画只需渲染一次，日期和倒计时使用定时任务所在时区的同一天
 */
internal object IdleRenderer {
    private const val WIDTH = 1200
    private const val MARGIN = 78
    private const val CONTENT = WIDTH - 2 * MARGIN
    private const val HOLIDAY_HEIGHT = 156
    private val labels = TextTemplates("bot.plugin.leisure.idle.card")
    private val ink = Color(0x12384b)
    private val muted = Color(0x587783)
    private val teal = Color(0x007c79)
    private val date = DateTimeFormatter.ofPattern("yyyy.MM.dd   EEEE", Locale.CHINA)
    private val monthDay = DateTimeFormatter.ofPattern("M月d日")
    private val face by lazy {
        val font = ImageUtils.font()
        if (font.family == Font.SANS_SERIF) ImageUtils.font(families = listOf("PingFang SC")) else font
    }

    private val seaside by lazy {
        val resource = checkNotNull(javaClass.getResourceAsStream("/plugins/leisure/idle/seaside.svg"))
        ImageUtils.svg(resource.use { it.readBytes() }, width = WIDTH).toBufferedImage()
    }

    fun render(today: LocalDate, calendar: HolidayCalendar, tip: String): ByteArray {
        val holidays = calendar.upcoming(today)
        val footer = if (holidays.isEmpty()) 964 else 1084 + holidays.size * HOLIDAY_HEIGHT
        return ImageUtils.canvas(WIDTH, footer + 150, opaque = true) {
            background(Color.WHITE)
            image(seaside, 0, 0)
            translate(MARGIN, 0) {
                header(today, calendar.nextRest(today))
                translate(0, 636) { paydays(today) }
                if (holidays.isNotEmpty()) {
                    heading(labels("holidays"), 964)
                    for ([index, period] in holidays.withIndex()) {
                        translate(0, 1060 + index * HOLIDAY_HEIGHT) { holiday(today, period, index) }
                    }
                }
                translate(0, footer) { signature(tip) }
            }
        }.encodePng(compression = 3)
    }

    private fun font(size: Int, bold: Boolean = false): Font =
        face.deriveFont(if (bold) Font.BOLD else Font.PLAIN, size.toFloat())

    private fun ImageCanvas.header(today: LocalDate, rest: LocalDate?) {
        text(date.format(today), 2, 69, font(39, true), Color(0x186884))
        val title = labels("title")
        if (title.isNotBlank()) {
            rect(0, 226, 428, 22, Color(0xffdf74), 11)
            text(title, 0, 141, font(103, true), ink, 462, 1, ELLIPSIS, letterSpacing = 5.0)
        }
        val remaining = rest?.let { DAYS.between(today, it) }
        val key = when (remaining) {
            null -> "unknownRest"
            0L -> "restToday"
            1L -> "restTomorrow"
            else -> "rest"
        }
        text(labels(key, "days" to remaining), 2, 288, font(48, true), teal, 490, 1, ELLIPSIS)
    }

    private fun ImageCanvas.heading(label: String, y: Int) {
        if (label.isBlank()) return
        rect(0, y + 3, 11, 46, teal, 6)
        text(label, 34, y, font(52, true), ink, 512, 1, ELLIPSIS)
    }

    /**
     * 月末按实际月长计算，突出最近一次发薪日
     */
    private fun ImageCanvas.paydays(today: LocalDate) {
        heading(labels("salary"), 0)
        text(labels("dayOfYear", "day" to today.dayOfYear), 560, 13, font(33), muted,
            CONTENT - 560, 1, ELLIPSIS, TextAlign.RIGHT)
        val dates = paydayNumbers.map { labels("payday", "day" to it) to daysToPayday(today, it) } +
                (labels("monthEnd") to daysToPayday(today, 31))
        val nearest = dates.minOf { [_, days] -> days }
        val span = CONTENT / dates.size
        rect(0, 91, CONTENT, 179, Color(0xeff9f8), 36)
        for ([index, payday] in dates.withIndex()) {
            val [label, remaining] = payday
            val selected = remaining == nearest
            translate(index * span, 91) {
                if (selected) rect(0, 0, span, 179, teal, 32)
                val amount = labels(if (remaining == 0L) "today" else "days", "days" to remaining)
                text(label, 0, 32, font(34), if (selected) Color.WHITE else muted, span, 1, ELLIPSIS, TextAlign.CENTER)
                text(amount, 0, 93, font(49, true), if (selected) Color.WHITE else ink,
                    span, 1, ELLIPSIS, TextAlign.CENTER)
            }
        }
    }

    private fun ImageCanvas.holiday(today: LocalDate, period: HolidayPeriod, index: Int) {
        val [name, start, end] = period
        val accent = if (index == 0) Color(0xf0754d) else Color(0x159d9c)
        rect(0, 0, 119, 115, if (index == 0) Color(0xfff0e7) else Color(0xe4f7f6), 22)
        rect(0, 0, 119, 38, accent, 18)
        rect(0, 19, 119, 21, accent)
        text(labels("month", "month" to start.monthValue), 0, 7, font(26, true), Color.WHITE,
            119, 1, ELLIPSIS, TextAlign.CENTER)
        text(start.dayOfMonth.toString(), 0, 53, font(50, true), ink, 119, 1, ELLIPSIS, TextAlign.CENTER)
        text(name, 155, 2, font(46, true), ink, 530, 1, ELLIPSIS)
        val range = if (start == end) monthDay.format(start) else labels(
            "range", "start" to monthDay.format(start), "end" to monthDay.format(end)
        )
        val duration = labels("duration", "range" to range, "length" to period.days)
        text(duration, 155, 76, font(32), muted, 548, 1, ELLIPSIS)
        val days = DAYS.between(today, start)
        val distance = labels(if (days <= 0) "holiday" else "upcoming", "days" to days.coerceAtLeast(0))
        text(distance, 720, 36, font(43, true), teal, CONTENT - 720, 1, ELLIPSIS, TextAlign.RIGHT)
    }

    private fun ImageCanvas.signature(tip: String) {
        line(0, 0, CONTENT, 0, Color(0xd9e8eb), 3f, floatArrayOf(12f, 10f))
        logo(-4, 46, 58)
        text(labels("signature"), 66, 55, font(39, true), ink, 160, 1, ELLIPSIS)
        if (tip.isNotBlank()) text(tip, 240, 57, font(34), muted, CONTENT - 240, 1, ELLIPSIS, TextAlign.RIGHT)
    }
}
