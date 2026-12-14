package com.blr19c.falowp.bot.plugins.image.engine.render

import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextMetrics
import com.blr19c.falowp.bot.plugins.image.TextOverflow
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import java.awt.*
import java.awt.font.FontRenderContext
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.image.BufferedImage
import java.text.AttributedString
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.ceil

/**
 * 水印、画布和文字测量共用相同的字形、回退字体和像素边界
 */
internal object TextWatermark {
    private val context = FontRenderContext(null, true, true)

    fun configure(graphics: Graphics2D) {
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    private fun spaced(font: Font, spacing: Double): Font {
        require(font.size2D.isFinite() && font.size2D > 0 && spacing.isFinite()) { "无效的字号或字间距" }
        if (spacing == 0.0) return font
        return font.deriveFont(mapOf(TextAttribute.TRACKING to (spacing / font.size2D).toFloat()))
    }

    /**
     * 某些系统会把缺字自动映射到其他字体，canDisplay仍返回true
     * 有显式回退顺序时先核对主字体的字形范围，再交给系统兜底
     */
    private class Coverage(val font: Font, text: String, preferPhysical: Boolean) {
        private val glyphs = if (preferPhysical && text.any { it.code > 127 }) {
            font.createGlyphVector(context, text)
        } else null

        fun contains(index: Int, codePoint: Int): Boolean {
            if (!font.canDisplay(codePoint)) return false
            if (glyphs == null || codePoint <= 127) return true
            return glyphs.getGlyphCode(index) in 0 until font.numGlyphs
        }
    }

    private fun styled(text: String, font: Font, fallback: List<Font>): AttributedString? {
        val families = if (fallback.isEmpty()) ImageFonts.fallback else fallback + ImageFonts.fallback
        val primary = Coverage(font, text, families.isNotEmpty())
        var index = 0
        var result: AttributedString? = null
        val alternatives by lazy(LazyThreadSafetyMode.NONE) {
            val tracking = font.attributes[TextAttribute.TRACKING]
            (families + Font(Font.DIALOG, Font.PLAIN, 1)).mapIndexed { position, candidate ->
                val sized = candidate.deriveFont(font.style, font.size2D)
                val face = if (tracking == null) sized else sized.deriveFont(mapOf(TextAttribute.TRACKING to tracking))
                Coverage(face, text, position < families.size)
            }
        }
        //合并同一备用字体的连续区段，避免长段中文逐字添加属性
        var runStart = 0
        var runFont: Font? = null
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val alternate = if (primary.contains(index, codePoint)) null
            else alternatives.firstOrNull { it.contains(index, codePoint) }?.font
            if (alternate !== runFont) {
                if (result == null) {
                    result = AttributedString(text)
                    result.addAttribute(TextAttribute.FONT, font)
                }
                if (runFont != null) result.addAttribute(TextAttribute.FONT, runFont, runStart, index)
                runFont = alternate
                runStart = index
            }
            index += Character.charCount(codePoint)
        }
        if (runFont != null) result?.addAttribute(TextAttribute.FONT, runFont, runStart, index)
        return result
    }

    fun layout(text: String, font: Font, fallback: List<Font>): TextLayout {
        val styled = styled(text, font, fallback) ?: return TextLayout(text, font, context)
        return TextLayout(styled.iterator, context)
    }

    internal class Line(val text: String, val layout: TextLayout) {
        val bounds = TextBounds.measure(layout, context)
        val advance = ceil(layout.ascent + layout.descent + layout.leading).toInt()
    }

    internal class Block(val lines: List<Line>, private val lineSpacing: Int) {
        val metrics = measure()

        private fun measure(): TextMetrics {
            var baseline = 0
            var top = Int.MAX_VALUE
            var bottom = Int.MIN_VALUE
            for (line in lines) {
                top = minOf(top, baseline + line.bounds.y)
                bottom = maxOf(bottom, baseline + line.bounds.y + line.bounds.height)
                baseline = Math.addExact(baseline, Math.addExact(line.advance, lineSpacing))
            }
            return TextMetrics(lines.maxOf { it.bounds.width }, bottom - top, -top, lines.size)
        }

        fun draw(graphics: Graphics2D, x: Int, y: Int, width: Int?, align: TextAlign) {
            var baseline = y + metrics.baseline
            for (line in lines) {
                val spare = (width ?: metrics.width) - line.bounds.width
                val left = when (align) {
                    TextAlign.LEFT -> 0
                    TextAlign.CENTER -> spare / 2
                    TextAlign.RIGHT -> spare
                }
                line.layout.draw(graphics, (x + left - line.bounds.x).toFloat(), baseline.toFloat())
                baseline += line.advance + lineSpacing
            }
        }
    }

    fun block(
        text: String, font: Font, maxWidth: Int?, maxLines: Int, overflow: TextOverflow,
        lineSpacing: Int, letterSpacing: Double, fallback: List<Font>
    ): Block {
        require((maxWidth == null || maxWidth > 0) && maxLines > 0 && lineSpacing >= 0)
        val face = spaced(font, letterSpacing)
        fun line(value: String) = Line(value, layout(value.ifEmpty { " " }, face, fallback))
        val lines = ArrayList<Line>()

        fun truncate(value: String): Line {
            val suffix = if (overflow == TextOverflow.ELLIPSIS) "…" else ""
            if (maxWidth == null) return line(value + suffix)
            var best = line(suffix)
            if (best.bounds.width > maxWidth) return line("")
            val breaks = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(value) }
            var low = 0
            var high = value.length
            while (low < high) {
                val mid = (low + high + 1) ushr 1
                val end = if (breaks.isBoundary(mid)) mid else breaks.following(mid)
                val candidate = line(value.substring(0, end).trimEnd() + suffix)
                if (candidate.bounds.width <= maxWidth) {
                    best = candidate
                    low = end
                } else high = breaks.preceding(end)
            }
            return best
        }

        val paragraphs = text.lineSequence().iterator()
        while (paragraphs.hasNext() && lines.size < maxLines) {
            val value = paragraphs.next()
            val whole = if (maxWidth == null || value.length < 256) line(value) else null
            if (whole != null && (maxWidth == null || whole.bounds.width <= maxWidth)) {
                lines += if (lines.size + 1 == maxLines && paragraphs.hasNext()) truncate(value) else whole
                continue
            }
            val width = requireNotNull(maxWidth)
            val paragraph = styled(value, face, fallback) ?: AttributedString(value).apply {
                addAttribute(TextAttribute.FONT, face)
            }
            val breaker = LineBreakMeasurer(paragraph.iterator, context)
            val characters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(value) }
            while (breaker.position < value.length && lines.size < maxLines) {
                val start = breaker.position
                var end = breaker.nextOffset(width.toFloat())
                if (!characters.isBoundary(end)) end = characters.preceding(end)
                if (end <= start) end = characters.following(start)
                var current = line(value.substring(start, end))
                while (current.bounds.width > width && characters.preceding(end) > start) {
                    end = characters.preceding(end)
                    current = line(value.substring(start, end))
                }
                if (lines.size + 1 == maxLines && (end < value.length || paragraphs.hasNext() || current.bounds.width > width)) {
                    current = truncate(if (maxLines == 1) value else current.text)
                }
                lines += current
                breaker.position = end
            }
        }
        return Block(lines, lineSpacing)
    }

    fun render(text: String, font: Font, color: Color): BufferedImage {
        val block = block(text, font, null, Int.MAX_VALUE, TextOverflow.CLIP, 0, 0.0, emptyList())
        val (width, height) = block.metrics
        val imageWidth = width.coerceAtLeast(1)
        checkImageSize(imageWidth, height)
        val image = BufferedImage(imageWidth, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            configure(graphics)
            graphics.color = color
            block.draw(graphics, 0, 0, null, TextAlign.LEFT)
        } finally {
            graphics.dispose()
        }
        return image
    }
}
