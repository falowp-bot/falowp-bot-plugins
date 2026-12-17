package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import java.awt.Font
import java.awt.image.BufferedImage

/**
 * 左侧完整展示主播头像，右侧根据昵称和标题的实际行高居中
 */
internal class BiliLiveCard(private val card: BiliCard, private val portrait: BufferedImage?) {
    private val started = card.label == BiliCardLabel.LIVE_START
    private val accent = if (started) BiliSky.SUNSET.accent else BiliSky.NIGHT.accent
    private val title = card.title.trim().take(180)
    private val titleFont = BiliCardFonts.font(47)
    private val author = card.author.trim().take(128).ifBlank { cardText("unknownAuthor") }
    private val authorFont = sequenceOf(76, 68, 60)
        .map { BiliCardFonts.font(it, Font.BOLD) }
        .firstOrNull { ImageUtils.measureText(author, it).width <= SPAN }
        ?: BiliCardFonts.font(54, Font.BOLD)

    fun render(): ByteArray {
        val room = card.details.firstOrNull().orEmpty()
        val titleHeight = if (title.isEmpty()) 0 else ImageUtils.measureText(title, titleFont, SPAN, 3, ELLIPSIS, 9).height
        val authorHeight = ImageUtils.measureText(author, authorFont, SPAN, 1, ELLIPSIS).height
        val heading = authorHeight + if (titleHeight > 0) 32 + titleHeight else 0
        val textHeight = heading + if (room.isBlank()) 0 else 102
        val height = maxOf(AVATAR, textHeight)
        return BiliCardFrame.render(card, height) {
            translate(0, (height - AVATAR) / 2) {
                BiliCardFrame.portrait(this, portrait, author, AVATAR, accent)
            }
            translate(LEFT, (height - textHeight) / 2) {
                text(author, 0, 0, authorFont, BiliCardFrame.INK, SPAN, 1, ELLIPSIS)
                if (titleHeight > 0) {
                    text(title, 0, authorHeight + 32, titleFont, BiliCardFrame.BODY, SPAN, 3, ELLIPSIS, lineSpacing = 9)
                }
                if (room.isNotBlank()) translate(0, heading + 54) { roomLabel(room) }
            }
        }
    }

    private fun ImageCanvas.roomLabel(room: String) {
        val bars = if (started) listOf(18, 34, 48, 22, 34, 14) else listOf(8, 14, 24, 12, 18, 8)
        for ([index, size] in bars.withIndex()) {
            rect(index * 10, 24 - size / 2, 6, size, accent, 3)
        }
        text(room, 76, 4, BiliCardFonts.font(36, Font.BOLD), accent, SPAN - 76, 1, ELLIPSIS)
    }

    companion object {
        const val AVATAR = 352
        private const val LEFT = AVATAR + 80
        private const val SPAN = BiliCardFrame.CONTENT - LEFT
    }
}
