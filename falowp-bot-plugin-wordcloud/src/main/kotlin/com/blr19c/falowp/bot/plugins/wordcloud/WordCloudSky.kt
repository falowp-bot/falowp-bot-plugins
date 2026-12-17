package com.blr19c.falowp.bot.plugins.wordcloud

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import java.awt.Color
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import kotlin.random.Random

/**
 * 晚安词云的夜空。月亮和山景分别锚定上下边缘，词云区域只保留暗星
 */
internal object WordCloudSky {
    private val night = Color(0x111432)

    fun draw(canvas: ImageCanvas) = with(canvas) {
        background(linearGradient(0, 0, 0, height, Color(0x181947), Color(0x354177)))
        rect(0, 0, width, height, radialGradient(60, 120, 830, Color(71, 90, 180, 120), Color(71, 90, 180, 0)))
        rect(0, height - 480, width, 480, linearGradient(0, height - 480, 0, height - 36, Color(127, 85, 198, 0), Color(0x8663cf)))
        rect(0, height - 370, width, 370, radialGradient(790, height, 370, Color(0xffae9c), Color(255, 144, 155, 0)))
        stars()
        translate(984, 156) { moon() }
        translate(0, height) { hills() }
    }

    private fun ImageCanvas.stars() {
        val random = Random(27)
        repeat(height / 4) {
            val x = random.nextInt(width)
            val y = random.nextInt(height)
            val edge = x < 84 || x > width - 84 || y > height - 240 || y < 238 && x > 480
            val alpha = if (edge) random.nextInt(80, 224) else random.nextInt(25, 74)
            circle(x, y, random.nextInt(1, 4), Color(255, 252, 228, alpha))
        }
        sparkle(516, 101, 14)
        sparkle(552, 76, 6)
        sparkle(1126, 266, 12)
        sparkle(61, height - 356, 10)
        sparkle(700, height - 190, 9)
        translate(693, 185) { comet() }
        translate(791, 85) { scale(0.54) { comet() } }
    }

    private fun ImageCanvas.comet() {
        path(linearGradient(0, 0, 240, -125, Color.WHITE, Color(143, 196, 255, 0))) {
            moveTo(0.0, -3.0)
            lineTo(255.0, -135.0)
            lineTo(0.0, 3.0)
        }
        circle(0, 0, 28, radialGradient(0, 0, 28, Color(141, 215, 255, 170), Color(141, 215, 255, 0)))
        circle(0, 0, 4, Color.WHITE)
    }

    private fun ImageCanvas.sparkle(x: Int, y: Int, size: Int) = translate(x, y) {
        scale(size.toDouble()) {
            path(Color(0xffebb9)) {
                moveTo(0.0, -1.25)
                quadTo(0.15, -0.14, 1.0, 0.0)
                quadTo(0.15, 0.14, 0.0, 1.25)
                quadTo(-0.15, 0.14, -1.0, 0.0)
                quadTo(-0.15, -0.14, 0.0, -1.25)
            }
        }
    }

    private fun ImageCanvas.moon() {
        circle(0, 0, 154, radialGradient(0, 0, 154, Color(255, 207, 145, 115), Color(255, 207, 145, 0)))
        val moon = Area(Ellipse2D.Double(-87.0, -87.0, 174.0, 174.0))
        moon.subtract(Area(Ellipse2D.Double(-36.0, -118.0, 149.0, 149.0)))
        path(moon, linearGradient(0, -84, 0, 84, Color(0xfffbdd), Color(0xffcf84)))
        sparkle(44, -36, 19)
        sparkle(88, -68, 7)
    }

    private fun ImageCanvas.hills() {
        path(Color(0x545299)) {
            moveTo(0.0, -236.0)
            curveTo(201.0, -250.0, 328.0, -88.0, 532.0, -132.0)
            curveTo(800.0, -200.0, 865.0, -22.0, 1200.0, -248.0)
            lineTo(1200.0, 0.0)
            lineTo(0.0, 0.0)
        }
        path(Color(0x30356c)) {
            moveTo(0.0, -166.0)
            curveTo(290.0, -240.0, 543.0, -42.0, 822.0, -107.0)
            quadTo(1060.0, -139.0, 1200.0, -217.0)
            lineTo(1200.0, 0.0)
            lineTo(0.0, 0.0)
        }
        path(night) {
            moveTo(0.0, -176.0)
            curveTo(238.0, -171.0, 427.0, -51.0, 683.0, -82.0)
            curveTo(909.0, -108.0, 967.0, -173.0, 1200.0, -143.0)
            lineTo(1200.0, 0.0)
            lineTo(0.0, 0.0)
        }
        translate(960, -128) { cat() }
    }

    private fun ImageCanvas.cat() {
        path(night) {
            moveTo(-57.0, 9.0)
            quadTo(-57.0, -39.0, -29.0, -66.0)
            quadTo(-51.0, -83.0, -44.0, -137.0)
            lineTo(-17.0, -116.0)
            quadTo(0.0, -120.0, 18.0, -114.0)
            lineTo(43.0, -135.0)
            quadTo(52.0, -90.0, 26.0, -66.0)
            quadTo(54.0, -35.0, 51.0, 5.0)
        }
        path(stroke = night, strokeWidth = 16f) {
            moveTo(35.0, -10.0)
            curveTo(120.0, -2.0, 83.0, -75.0, 127.0, -77.0)
        }
        circle(127, -77, 8, night)
    }
}
