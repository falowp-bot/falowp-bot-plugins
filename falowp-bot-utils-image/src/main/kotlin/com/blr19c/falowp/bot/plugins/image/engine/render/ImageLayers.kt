package com.blr19c.falowp.bot.plugins.image.engine.render

import com.blr19c.falowp.bot.plugins.image.spi.EditStep
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import java.awt.*
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * 只有依赖上一步尺寸的图层才在执行时创建
 */
internal object ImageLayers {
    private inline fun layer(width: Int, height: Int, block: Graphics2D.() -> Unit): BufferedImage {
        checkImageSize(width, height)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            block(graphics)
        } finally {
            graphics.dispose()
        }
        return image
    }

    fun round(width: Int, height: Int, radius: Double) = layer(width, height) {
        val diameter = minOf(radius * 2, minOf(width, height).toDouble())
        fill(RoundRectangle2D.Double(0.0, 0.0, width.toDouble(), height.toDouble(), diameter, diameter))
    }

    fun border(width: Int, height: Int, step: EditStep.Border) = layer(width, height) {
        val edge = minOf(width, height)
        val diameter = minOf(step.radius, edge / 2) * 2
        color = step.color
        fillRoundRect(0, 0, width, height, diameter, diameter)
        if (step.size <= (edge - 1) / 2) {
            composite = AlphaComposite.Clear
            val inner = maxOf(0, diameter - step.size * 2)
            fillRoundRect(step.size, step.size, width - step.size * 2, height - step.size * 2, inner, inner)
        }
    }

    fun paint(width: Int, height: Int, fill: Paint) = layer(width, height) {
        paint = fill
        fillRect(0, 0, width, height)
    }
}
