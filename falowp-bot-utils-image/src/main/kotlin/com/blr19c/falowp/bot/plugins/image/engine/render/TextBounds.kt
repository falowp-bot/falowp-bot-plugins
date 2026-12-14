package com.blr19c.falowp.bot.plugins.image.engine.render

import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Rectangle
import java.awt.font.FontRenderContext
import java.awt.font.TextLayout
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import kotlin.math.ceil

/**
 * 部分字体的抗锯齿边缘超出Java2D报告的字形范围
 * 用与画布相同的渲染参数测量非透明像素，空白行保留行高
 */
internal object TextBounds {
    private val scratch = ThreadLocal.withInitial { BufferedImage(256, 64, BufferedImage.TYPE_INT_ARGB) }

    fun measure(layout: TextLayout, context: FontRenderContext): Rectangle {
        val bounds = layout.getPixelBounds(context, 0f, 0f).union(layout.bounds.bounds)
        if (bounds.isEmpty) return blank(layout)
        bounds.grow(2, 2)
        //超长文本在换行和省略时也会参与测量，避免为中间结果分配大块内存
        if (bounds.width.toLong() * bounds.height > 4_000_000) return bounds
        val image = scratch.get().takeIf { bounds.width <= it.width && bounds.height <= it.height }
            ?: BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            graphics.composite = AlphaComposite.Clear
            graphics.fillRect(0, 0, bounds.width, bounds.height)
            graphics.composite = AlphaComposite.SrcOver
            graphics.color = Color.WHITE
            TextWatermark.configure(graphics)
            layout.draw(graphics, -bounds.x.toFloat(), -bounds.y.toFloat())
        } finally {
            graphics.dispose()
        }
        val data = (image.raster.dataBuffer as DataBufferInt).data
        var left = bounds.width
        var right = -1
        var top = bounds.height
        var bottom = -1
        for (y in 0 until bounds.height) {
            val row = y * image.width
            var x = 0
            while (x < bounds.width && data[row + x] == 0) x++
            if (x == bounds.width) continue
            left = minOf(left, x)
            top = minOf(top, y)
            bottom = y
            x = bounds.width - 1
            while (x > right && data[row + x] == 0) x--
            right = maxOf(right, x)
        }
        if (right < left) return blank(layout)
        return Rectangle(bounds.x + left, bounds.y + top, right - left + 1, bottom - top + 1)
    }

    private fun blank(layout: TextLayout) =
        Rectangle(0, -ceil(layout.ascent).toInt(), 0, ceil(layout.ascent + layout.descent).toInt())
}
