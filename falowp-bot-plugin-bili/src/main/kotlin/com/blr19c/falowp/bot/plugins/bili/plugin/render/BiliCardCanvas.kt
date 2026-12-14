package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import java.awt.Color
import java.awt.Font
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * 动态、直播和视频摘要共用的卡片布局
 * 各段按实际排版高度定位，整张卡片只编码一次
 */
internal class BiliCardCanvas(private val card: BiliCard, private val pictures: List<BufferedImage>) {
    private val author = card.author.ifBlank { "哔哩哔哩" }
    private val title = Paragraph(card.title.take(160), ImageUtils.font(35, Font.BOLD), 3)
    private val body = Paragraph(
        card.body.take(1800).takeUnless { it == card.title && card.title.length <= 160 }.orEmpty(),
        ImageUtils.font(25), 64
    )
    private val details = card.details.filter { it.isNotBlank() }.take(8).map {
        Paragraph(it.take(160), ImageUtils.font(22), 3, CONTENT - 52)
    }
    private val pictureHeight = when (pictures.size) {
        0 -> 0
        1 -> pictures.first().height.coerceAtMost(480)
        else -> (CONTENT - (pictures.size - 1) * GAP) / pictures.size
    }

    fun render(): ByteArray {
        val titleY = 158
        val bodyY = titleY + title.height + if (title.height > 0) 18 else 0
        val pictureY = bodyY + body.height + if (body.height > 0) 24 else 0
        val detailsY = pictureY + pictureHeight + if (pictures.isEmpty()) 0 else 24
        val detailsHeight = if (details.isEmpty()) 0 else 30 + details.sumOf { it.height + 14 }
        val footerY = detailsY + detailsHeight + 12
        return ImageUtils.canvas(900, footerY + 112, opaque = true) {
            background(linearGradient(0, 0, width, height, Color(0xffe4ef), Color(0xe1efff)))
            rect(30, 30, width - 60, height - 60, Color.WHITE, radius = 32)
            header()
            title.draw(this, LEFT, titleY, Color(0x18253e))
            body.draw(this, LEFT, bodyY, Color(0x3a475e))
            gallery(pictureY)
            if (details.isNotEmpty()) {
                rect(LEFT, detailsY, CONTENT, detailsHeight, Color(0xf3f6fc), radius = 18)
                var top = detailsY + 22
                for (detail in details) {
                    detail.draw(this, LEFT + 26, top, Color(0x425576))
                    top += detail.height + 14
                }
            }
            line(LEFT, footerY, LEFT + CONTENT, footerY, Color(0xe8ecf3), 2f)
            text("哔哩哔哩", LEFT, footerY + 22, ImageUtils.font(22, Font.BOLD), PINK)
            text(
                card.url, LEFT + 120, footerY + 24, ImageUtils.font(19), MUTED,
                CONTENT - 120, 1, ELLIPSIS, TextAlign.RIGHT
            )
        }.encodePng(compression = 1)
    }

    private fun ImageCanvas.header() {
        val initial = author.substring(0, author.offsetByCodePoints(0, 1))
        circle(106, 96, 36, linearGradient(70, 60, 142, 132, Color(0xff87af), Color(0xf04b8c)))
        text(initial, 70, 74, ImageUtils.font(33, Font.BOLD), Color.WHITE, 72, 1, ELLIPSIS, TextAlign.CENTER)
        text(author, 164, 59, ImageUtils.font(28, Font.BOLD), Color(0x223251), 480, 1, ELLIPSIS)
        text(TIME.format(Instant.ofEpochSecond(card.timestamp)), 164, 104, ImageUtils.font(20), MUTED)
        rect(670, 69, 160, 54, Color(0xffedf4), radius = 27)
        text(card.label, 680, 80, ImageUtils.font(23, Font.BOLD), PINK, 140, 1, ELLIPSIS, TextAlign.CENTER)
    }

    /**
     * 单张配图等比完整显示，多张配图居中裁成等大的方格
     */
    private fun ImageCanvas.gallery(top: Int) {
        for ([index, picture] in pictures.withIndex()) {
            val single = pictures.size == 1
            val size = if (single) CONTENT else pictureHeight
            val left = LEFT + index * (size + GAP)
            val ratio = if (single) pictureHeight.toDouble() / picture.height
            else size.toDouble() / minOf(picture.width, picture.height)
            val w = (picture.width * ratio).roundToInt().coerceAtLeast(1)
            val h = (picture.height * ratio).roundToInt().coerceAtLeast(1)
            rect(left, top, size, pictureHeight, Color(0xf4f6fa), radius = 18)
            val frame = RoundRectangle2D.Double(
                left.toDouble(), top.toDouble(), size.toDouble(), pictureHeight.toDouble(), 36.0, 36.0
            )
            clip(frame) {
                image(picture, left + (size - w) / 2, top + (pictureHeight - h) / 2, w, h)
            }
        }
    }

    /**
     * 测量和绘制使用相同的字体、宽度、行数与行距
     */
    private class Paragraph(
        private val value: String,
        private val font: Font,
        private val lines: Int,
        private val width: Int = CONTENT
    ) {
        val height = if (value.isBlank()) 0 else ImageUtils.measureText(value, font, width, lines, ELLIPSIS, 7).height

        fun draw(canvas: ImageCanvas, x: Int, y: Int, color: Color) {
            if (height > 0) canvas.text(value, x, y, font, color, width, lines, ELLIPSIS, lineSpacing = 7)
        }
    }

    private companion object {
        const val LEFT = 70
        const val CONTENT = 760
        const val GAP = 14
        val PINK = Color(0xd33575)
        val MUTED = Color(0x76849b)
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm").withZone(ZoneId.of("Asia/Shanghai"))
    }
}
