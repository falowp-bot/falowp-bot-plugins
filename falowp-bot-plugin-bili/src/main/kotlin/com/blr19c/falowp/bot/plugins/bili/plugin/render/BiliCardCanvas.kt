package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.AVATAR
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.BODY
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.CONTENT
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.GAP
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.INK
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.MUTED
import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage

/**
 * 动态以正文为主，视频优先展示封面和摘要
 * 所有坐标相对于卡片内容区域，测量和绘制共用同一组排版参数
 */
internal class BiliCardCanvas(
    private val card: BiliCard,
    private val pictures: List<BufferedImage>,
    private val avatar: BufferedImage?
) {
    fun summary(): ByteArray {
        val cover = pictures.firstOrNull()?.fit(CONTENT, 650)
        val title = headline(54)
        val body = Paragraph(card.body, 37, CONTENT, 64)
        val timeWidth = card.chapters.maxOfOrNull { ImageUtils.measureText(it.time, CLOCK).width } ?: 0
        val chapters = card.chapters.map { Chapter(it, timeWidth.coerceAtMost(180)) }
        val titleY = AVATAR + 48 + (cover?.let { it.height + 44 } ?: 0)
        val headingY = titleY + title.space(50)
        val heading = cardText("summaryHeading")
        val bodyY = if (heading.isBlank()) headingY else headingY + 72
        val chaptersY = bodyY + body.space(44)
        val bottom = if (chapters.isEmpty()) bodyY + body.height else chaptersY + chapters.sumOf { it.height } - 24
        return BiliCardFrame.render(card, bottom) {
            author(CONTENT - 340, VIOLET)
            text(card.url.substringAfterLast('/'), CONTENT - 320, 37, BiliCardFonts.latin(31), MUTED,
                320, 1, ELLIPSIS, TextAlign.RIGHT)
            if (cover != null) {
                val x = (CONTENT - cover.width) / 2
                val y = AVATAR + 48
                cover.draw(this, x, y)
                if (card.duration > 0 && cover.width >= 240 && cover.height >= 120) {
                    duration(x + cover.width - 20, y + cover.height - 20)
                }
            }
            if (heading.isNotBlank()) {
                sparkle(18, headingY + 18, 20)
                sparkle(40, headingY + 4, 8)
                text(heading, 60, headingY, BiliCardFonts.font(40, Font.BOLD), VIOLET, CONTENT - 60, 1, ELLIPSIS)
            }
            title.draw(this, 0, titleY, INK)
            body.draw(this, 0, bodyY, BODY)
            var top = chaptersY
            for ([index, chapter] in chapters.withIndex()) {
                chapter.draw(this, top, index == chapters.lastIndex)
                top += chapter.height
            }
        }
    }

    fun dynamic(): ByteArray {
        val title = headline(50)
        val body = Paragraph(card.body.takeUnless { it == card.title }.orEmpty(), 38, CONTENT, 64)
        val quote = Paragraph(card.details.joinToString("\n"), 30, CONTENT - 64, 8)
        val gallery = gallery(pictures)
        val photoHeight = gallery.maxOfOrNull { it.height } ?: 0
        val titleY = AVATAR + 50
        val bodyY = titleY + title.space(24)
        val quoteY = bodyY + body.space(42)
        val photoY = quoteY + quote.space(82)
        val bottom = when {
            gallery.isNotEmpty() -> photoY + photoHeight
            quote.height > 0 -> quoteY + quote.height + 52
            body.height > 0 -> bodyY + body.height
            else -> titleY + title.height
        }
        return BiliCardFrame.render(card, bottom) {
            author(CONTENT, BiliSky.DAY.accent)
            title.draw(this, 0, titleY, INK)
            body.draw(this, 0, bodyY, BODY)
            if (quote.height > 0) {
                rect(0, quoteY, CONTENT, quote.height + 52, Color(0xeff7ff), 20)
                rect(0, quoteY + 22, 6, quote.height + 8, BiliSky.DAY.accent, 3)
                quote.draw(this, 32, quoteY + 26, BODY)
            }
            var left = (CONTENT - gallery.sumOf { it.width } - GAP * (gallery.size - 1)) / 2
            for (photo in gallery) {
                photo.draw(this, left, photoY + (photoHeight - photo.height) / 2)
                left += photo.width + GAP
            }
        }
    }

    /**
     * 长标题末尾的分区或作者信息可以独占一行时，保留完整的括号内容
     */
    private fun headline(size: Int): Paragraph {
        val title = card.title.trim().take(1800)
        val start = title.lastIndexOf('【')
        val font = BiliCardFonts.font(size, Font.BOLD)
        val separate = start > 0 && title.endsWith('】') && '\n' !in title &&
                ImageUtils.measureText(title, font).width > CONTENT &&
                ImageUtils.measureText(title.substring(start), font).width <= CONTENT &&
                ImageUtils.measureText(title.substring(0, start), font, CONTENT).lineCount <= 2
        val value = if (separate) title.substring(0, start).trimEnd() + "\n" + title.substring(start) else title
        return Paragraph(value, size, CONTENT, 3, bold = true)
    }

    private fun ImageCanvas.author(width: Int, accent: Color) {
        val name = card.author.ifBlank { cardText("unknownAuthor") }
        BiliCardFrame.portrait(this, avatar, name, AVATAR, accent)
        val font = BiliCardFonts.font(46, Font.BOLD)
        val top = (AVATAR - ImageUtils.measureText(name, font, width - 144, 1, ELLIPSIS).height) / 2
        text(name, 144, top, font, INK, width - 144, 1, ELLIPSIS)
    }

    private fun ImageCanvas.duration(right: Int, bottom: Int) {
        val label = formatDuration(card.duration)
        val font = BiliCardFonts.latin(26, Font.BOLD)
        val left = right - ImageUtils.measureText(label, font).width - 64
        rect(left, bottom - 48, right - left, 48, Color(0, 0, 0, 175), 14)
        translate(left + 18, bottom - 34) {
            path(Color.WHITE) {
                moveTo(0.0, 0.0)
                lineTo(0.0, 20.0)
                lineTo(16.0, 10.0)
                closePath()
            }
        }
        text(label, left + 46, bottom - 35, font, Color.WHITE)
    }

    private fun ImageCanvas.sparkle(x: Int, y: Int, radius: Int) = translate(x, y) {
        val r = radius.toDouble()
        path(linearGradient(-radius, -radius, radius, radius, Color(0x4288ff), Color(0xe549e4))) {
            moveTo(0.0, -r)
            quadTo(r * .18, -r * .18, r, 0.0)
            quadTo(r * .18, r * .18, 0.0, r)
            quadTo(-r * .18, r * .18, -r, 0.0)
            quadTo(-r * .18, -r * .18, 0.0, -r)
        }
    }

    private class Chapter(private val chapter: BiliChapter, private val timeWidth: Int) {
        private val left = 42 + timeWidth + 32
        private val title = Paragraph(chapter.title, 33, CONTENT - left, 3)
        val height = maxOf(34, title.height) + 24

        fun draw(canvas: ImageCanvas, top: Int, last: Boolean) {
            if (!last) canvas.line(12, top + 16, 12, top + 16 + height, Color(0xcfc7ee), 3f)
            canvas.circle(12, top + 16, 9, VIOLET)
            canvas.text(chapter.time, 42, top + 5, CLOCK, VIOLET, timeWidth, 1, ELLIPSIS)
            title.draw(canvas, left, top, BODY)
        }
    }

    private class Paragraph(value: String, size: Int, private val width: Int, private val lines: Int, bold: Boolean = false) {
        private val font = BiliCardFonts.font(size, if (bold) Font.BOLD else Font.PLAIN)
        private val text = value.trim().take(1800)
        val height = if (text.isBlank()) 0 else ImageUtils.measureText(text, font, width, lines, ELLIPSIS, 7).height

        fun space(gap: Int) = if (height == 0) 0 else height + gap

        fun draw(canvas: ImageCanvas, x: Int, y: Int, color: Color) {
            if (height > 0) canvas.text(text, x, y, font, color, width, lines, ELLIPSIS, lineSpacing = 7)
        }
    }

    private companion object {
        val CLOCK = BiliCardFonts.latin(30, Font.BOLD)
        val VIOLET = BiliSky.PLANET.accent
    }
}
