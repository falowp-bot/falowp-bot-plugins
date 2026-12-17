package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import com.blr19c.falowp.bot.system.systemZoneOffset
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * 页眉、正文和落款共用固定边距，正文从云层下方开始排版
 */
internal object BiliCardFrame {
    const val CONTENT = 1000
    const val AVATAR = 104
    const val GAP = 18
    private const val MARGIN = 80
    private const val TOP = 364
    private const val QR_SIZE = 656
    val INK = Color(0x192342)
    val BODY = Color(0x35415a)
    val MUTED = Color(0x69738c)
    private val time = DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm")

    fun login(url: String): ByteArray = render(BiliSky.DAWN, cardText("login"), cardText("scan"), QR_SIZE) {
        qrCode(url, (CONTENT - QR_SIZE) / 2, 0, QR_SIZE, foreground = INK)
    }

    fun render(card: BiliCard, contentHeight: Int, content: ImageCanvas.() -> Unit): ByteArray {
        val sky = when (card.label) {
            BiliCardLabel.LIVE_START -> BiliSky.SUNSET
            BiliCardLabel.LIVE_END -> BiliSky.NIGHT
            BiliCardLabel.DYNAMIC -> BiliSky.DAY
            BiliCardLabel.SUMMARY -> BiliSky.PLANET
        }
        val timestamp = Instant.ofEpochSecond(card.timestamp).atOffset(systemZoneOffset())
        return render(sky, card.label.text, time.format(timestamp), contentHeight, content)
    }

    private fun render(
        sky: BiliSky,
        title: String,
        note: String,
        contentHeight: Int,
        content: ImageCanvas.() -> Unit
    ): ByteArray {
        val rule = TOP + contentHeight + 66
        return ImageUtils.canvas(CONTENT + MARGIN * 2, rule + 136, opaque = true) {
            background(Color.WHITE)
            sky.draw(this, title)
            translate(MARGIN, TOP, content)
            translate(MARGIN, rule) {
                line(0, 0, CONTENT, 0, Color(0xe0e4ef), 3f, floatArrayOf(12f, 10f))
                logo(-4, 40, 56)
                val brand = cardText("signature")
                if (brand.isNotBlank()) {
                    val brandFont = BiliCardFonts.font(38, Font.BOLD)
                    val brandTop = 68 - ImageUtils.measureText(brand, brandFont, 280, 1, ELLIPSIS).height / 2
                    text(brand, 64, brandTop, brandFont, INK, 280, 1, ELLIPSIS)
                }
                if (note.isBlank()) return@translate
                val font = if (sky == BiliSky.DAWN) BiliCardFonts.font(32) else BiliCardFonts.latin(34)
                val top = 68 - ImageUtils.measureText(note, font, CONTENT - 360, 1, ELLIPSIS).height / 2
                text(note, 360, top, font, MUTED, CONTENT - 360, 1, ELLIPSIS, TextAlign.RIGHT)
            }
        }.encodePng(compression = 3)
    }

    /**
     * 装饰只延伸到头像外侧，保留原图的宽高比和四角
     */
    fun portrait(canvas: ImageCanvas, face: BufferedImage?, author: String, size: Int, accent: Color) = with(canvas) {
        val photo = face?.fit(size, size)
        val w = photo?.width ?: size
        val h = photo?.height ?: size
        val x = (size - w) / 2
        val y = (size - h) / 2
        val border = size / 32
        rotate(-6.0, size / 2, size / 2) {
            rect(x - border, y - border, w + border * 2, h + border * 2, Color(accent.red, accent.green, accent.blue, 52), border * 2)
        }
        rect(x - border, y - border, w + border * 2, h + border * 2, Color.WHITE, border, Color(0xe5e9f1), 2f)
        if (photo != null) {
            photo.draw(this, x, y)
        } else {
            rect(0, 0, size, size, linearGradient(0, 0, size, size, accent, accent.brighter()))
            if (author.isBlank()) return@with
            val initial = author.substring(0, author.offsetByCodePoints(0, 1))
            val font = BiliCardFonts.font(size / 2, Font.BOLD)
            val top = (size - ImageUtils.measureText(initial, font).height) / 2
            text(initial, 0, top, font, Color.WHITE, size, 1, ELLIPSIS, TextAlign.CENTER)
        }
    }
}
