package com.blr19c.falowp.bot.plugins.wordcloud

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.pluginConfig
import com.blr19c.falowp.bot.system.resource.toMediaResource
import java.awt.Color
import java.awt.Font
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 晚安词云与随图文案共用统计日期，补发时保留原日期
 */
internal object WordCloudRenderer {
    private val dateFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd   EEEE", Locale.SIMPLIFIED_CHINESE)

    /**
     * 使用词云的统计日期生成随图文案，留空时只发送图片
     */
    fun message(
        words: Map<String, Int>, day: LocalDate, limited: Boolean, checkActive: () -> Unit
    ): SendMessageChain? {
        val image = render(words, day, limited, checkActive)?.toMediaResource() ?: return null
        val key = if (limited) "limited" else "daily"
        val caption = pluginConfig("captions.$key").toJsonNode().asString("").replace("{date}", day.toString())
        return SendMessage {
            if (caption.isNotBlank()) text(caption)
            image(image)
        }
    }

    /**
     * 词语较少时收起空白，词云按实际占用区域居中
     */
    fun render(
        frequencies: Map<String, Int>,
        day: LocalDate,
        limited: Boolean,
        checkActive: () -> Unit = {}
    ): ByteArray? {
        val words = WordCloudLayout.layout(frequencies, checkActive)
        if (words.isEmpty()) return null
        val left = words.minOf { it.bounds.x }
        val top = words.minOf { it.bounds.y }
        val right = words.maxOf { it.bounds.x + it.bounds.width }
        val bottom = words.maxOf { it.bounds.y + it.bounds.height }
        val cloudHeight = maxOf(300, bottom - top)
        val date = dateFormat.format(day) + if (limited) "   ·   部分记录" else ""
        checkActive()
        return ImageUtils.canvas(1200, 254 + cloudHeight + 266, opaque = true) {
            WordCloudSky.draw(this)
            text("今日词云", 78, 68, ImageUtils.font(86, Font.BOLD), Color.WHITE, letterSpacing = 4.0)
            text(date, 82, 181, ImageUtils.font(34), Color(0xc0d4ff))
            translate((width - right - left) / 2, 254 + (cloudHeight - bottom - top) / 2) {
                for ([word, bounds] in words) image(word, bounds.x, bounds.y)
            }
            logo(72, height - 111, 60)
            text("小花落", 146, height - 100, ImageUtils.font(38, Font.BOLD), Color.WHITE)
            checkActive()
        }.encodePng(compression = 3)
    }
}
