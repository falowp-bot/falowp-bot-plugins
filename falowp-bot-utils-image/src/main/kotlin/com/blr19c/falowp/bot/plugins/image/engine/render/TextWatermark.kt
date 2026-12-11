package com.blr19c.falowp.bot.plugins.image.engine.render

import java.awt.Color
import java.awt.Font
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.text.AttributedString
import javax.imageio.ImageIO
import kotlin.math.ceil

internal object TextWatermark {

    private class Line(val layout: TextLayout, val baseline: Int)

    fun render(text: String, font: Font, color: Color): ByteArray {
        val context = FontRenderContext(null, true, true)
        val metrics = font.getLineMetrics(" ", context)
        val bounds = Rectangle(0, 0, -1, -1)
        var baseline = 0
        val lines = text.lines().map { line ->
            val layout = layout(line.ifEmpty { " " }, font, context)
            val pixels = layout.getPixelBounds(context, 0f, baseline.toFloat())
            if (pixels.isEmpty) {
                bounds.add(Rectangle(0, baseline - ceil(metrics.ascent).toInt(), 1, ceil(metrics.height).toInt()))
            } else {
                bounds.add(pixels)
            }
            Line(layout, baseline).also {
                baseline += ceil(layout.ascent + layout.descent + layout.leading).toInt()
            }
        }
        val image =
            BufferedImage(bounds.width.coerceAtLeast(1), bounds.height.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            graphics.color = color
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            for (line in lines) {
                line.layout.draw(graphics, -bounds.x.toFloat(), (line.baseline - bounds.y).toFloat())
            }
        } finally {
            graphics.dispose()
        }
        val output = ByteArrayOutputStream()
        ImageIO.write(image, "png", output)
        return output.toByteArray()
    }

    private fun layout(text: String, font: Font, context: FontRenderContext): TextLayout {
        var index = font.canDisplayUpTo(text)
        if (index < 0) return TextLayout(text, font, context)

        val fallback = font.deriveFont(mapOf(TextAttribute.FAMILY to Font.DIALOG))
        val styled = AttributedString(text)
        styled.addAttribute(TextAttribute.FONT, font)
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val end = index + Character.charCount(codePoint)
            if (!font.canDisplay(codePoint) && fallback.canDisplay(codePoint)) {
                styled.addAttribute(TextAttribute.FONT, fallback, index, end)
            }
            index = end
        }
        return TextLayout(styled.iterator, context)
    }
}
