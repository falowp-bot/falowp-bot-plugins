package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.TextOverflow.ELLIPSIS
import java.awt.Color
import java.awt.Font
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import kotlin.random.Random

/**
 * 通知页眉。天体、云层和星轨在同一个坐标系中绘制，不依赖封面色调和网络资源
 */
internal enum class BiliSky(
    private val zenith: Int,
    private val horizon: Int,
    private val glow: Int,
    val accent: Color
) {
    SUNSET(0x9a407d, 0xff9297, 0xffb45e, Color(0xd63167)),
    NIGHT(0x25265d, 0x8874d8, 0x447ddd, Color(0x6051bc)),
    DAY(0x2464ad, 0x71d6ee, 0x52beed, Color(0x007bb0)),
    PLANET(0x5141a6, 0xdf8cd0, 0xec8fbc, Color(0x6746bd)),
    DAWN(0x2862a5, 0x76b1ed, 0xc18fc6, Color(0x256eb6));

    fun draw(canvas: ImageCanvas, title: String) = with(canvas) {
        rect(0, 0, width, HEIGHT, linearGradient(250, 0, 320, HEIGHT, Color(zenith), Color(horizon)))
        rect(0, 0, width, HEIGHT, radialGradient(874, 196, 570, Color(glow), Color(glow, true)))
        stars()
        translate(866, 148) {
            when (this@BiliSky) {
                NIGHT -> moon()
                PLANET -> planet()
                SUNSET -> sun()
                DAY -> translate(0, -10) { paperPlane() }
                DAWN -> translate(0, -24) { scale(0.85) { scanner() } }
            }
        }
        clouds()
        translate(80, 59) { wordmark() }
        text(title, 76, 134, BiliCardFonts.font(88, Font.BOLD), Color.WHITE, 660, 1, ELLIPSIS, letterSpacing = 4.0)
    }

    private fun ImageCanvas.wordmark() {
        val white = Color.WHITE
        line(9, 0, 18, 10, white, 5f)
        line(37, 0, 28, 10, white, 5f)
        rect(0, 10, 46, 33, radius = 8, stroke = white, strokeWidth = 5f)
        rect(11, 20, 6, 13, white, 3)
        rect(29, 20, 6, 13, white, 3)
        text("bilibili", 65, 3, BiliCardFonts.latin(46, Font.BOLD), white)
    }

    private fun ImageCanvas.stars() {
        // 固定星位，保证重试投递时生成相同的画面
        val random = Random(19)
        repeat(if (this@BiliSky == NIGHT) 95 else 40) {
            val x = random.nextInt(width)
            val y = random.nextInt(280)
            if (x > 475 || y < 35) circle(x, y, random.nextInt(1, 4), Color(255, 255, 255, random.nextInt(90, 220)))
        }
        for ([x, y, size] in listOf(Triple(566, 149, 14), Triple(674, 64, 8), Triple(1048, 84, 16), Triple(992, 122, 6))) {
            translate(x, y) {
                scale(size.toDouble()) {
                    path(Color.WHITE) {
                        moveTo(0.0, -1.25)
                        quadTo(0.12, -0.12, 0.9, 0.0)
                        quadTo(0.12, 0.12, 0.0, 1.25)
                        quadTo(-0.12, 0.12, -0.9, 0.0)
                        quadTo(-0.12, -0.12, 0.0, -1.25)
                    }
                }
            }
        }
        path(linearGradient(505, 225, 837, 21, Color.WHITE, Color(255, 255, 255, 0))) {
            moveTo(505.0, 225.0)
            quadTo(614.0, 133.0, 837.0, 21.0)
            quadTo(621.0, 135.0, 505.0, 225.0)
        }
        circle(505, 225, 4, Color.WHITE)
    }

    private fun ImageCanvas.sun() {
        circle(0, 0, 175, radialGradient(0, 0, 175, Color(0xffefb2), Color(255, 240, 165, 0)))
        for (radius in listOf(107, 119, 146)) {
            circle(0, 0, radius, stroke = Color(255, 255, 255, 78), strokeWidth = 2f)
        }
        circle(0, 0, 85, linearGradient(0, -85, 0, 85, Color.WHITE, Color(0xffe59a)))
    }

    private fun ImageCanvas.paperPlane() = rotate(10.0) {
        path(Color(0x84c4fc)) {
            moveTo(-51.0, 11.0)
            lineTo(-19.0, 69.0)
            lineTo(96.0, -100.0)
            closePath()
        }
        path(Color(0xc3e6ff)) {
            moveTo(-20.0, 70.0)
            lineTo(-18.0, 25.0)
            lineTo(24.0, 40.0)
            closePath()
        }
        path(Color.WHITE) {
            moveTo(-132.0, -9.0)
            lineTo(96.0, -100.0)
            lineTo(-49.0, 13.0)
            closePath()
        }
        path(linearGradient(0, 0, 0, 80, Color.WHITE, Color(0xe2f2ff))) {
            moveTo(-18.0, 25.0)
            lineTo(96.0, -100.0)
            lineTo(63.0, 61.0)
            closePath()
        }
    }

    private fun ImageCanvas.scanner() {
        for (angle in 0..270 step 90) {
            rotate(angle.toDouble()) {
                path(stroke = Color.WHITE, strokeWidth = 11f) {
                    moveTo(-82.0, -36.0)
                    lineTo(-82.0, -62.0)
                    quadTo(-82.0, -82.0, -62.0, -82.0)
                    lineTo(-36.0, -82.0)
                }
            }
        }
        rect(-60, -48, 120, 55, linearGradient(0, -48, 0, 7, Color(255, 255, 255, 0), Color(255, 255, 255, 157)))
        rect(-65, 2, 130, 10, Color.WHITE, 5)
    }

    private fun ImageCanvas.moon() {
        circle(0, 0, 156, radialGradient(0, 0, 156, Color(255, 236, 164, 155), Color(255, 236, 164, 0)))
        val crescent = Area(Ellipse2D.Double(-84.0, -84.0, 168.0, 168.0))
        crescent.subtract(Area(Ellipse2D.Double(-28.0, -110.0, 132.0, 132.0)))
        path(crescent, linearGradient(0, -84, 0, 84, Color.WHITE, Color(0xffdf97)))
        circle(39, -39, 8, Color(0xffefb7))
    }

    private fun ImageCanvas.planet() = rotate(-19.0) {
        val ring = Color(255, 244, 221, 210)
        ellipse(-154, -34, 308, 68, stroke = ring, strokeWidth = 9f)
        circle(0, 0, 83, linearGradient(-30, -74, 30, 72, Color(0xfff8cd), Color(0xff8899)))
        path(stroke = ring, strokeWidth = 9f) {
            moveTo(-154.0, 0.0)
            curveTo(-154.0, 45.0, 154.0, 45.0, 154.0, 0.0)
        }
        ellipse(-172, -44, 344, 88, stroke = Color(255, 255, 255, 140), strokeWidth = 2f)
    }

    /**
     * 远处的云透出天空颜色，近处的云与正文底色连续
     */
    private fun ImageCanvas.clouds() {
        path(Color(255, 255, 255, 87)) {
            moveTo(383.0, 318.0)
            curveTo(532.0, 291.0, 552.0, 206.0, 643.0, 226.0)
            curveTo(664.0, 172.0, 760.0, 180.0, 787.0, 221.0)
            curveTo(842.0, 193.0, 899.0, 233.0, 955.0, 174.0)
            quadTo(997.0, 134.0, 1048.0, 159.0)
            quadTo(1094.0, 97.0, 1160.0, 119.0)
            lineTo(1160.0, 350.0)
            lineTo(383.0, 350.0)
        }
        path(linearGradient(0, 162, 0, 348, Color(255, 254, 247, 222), Color(255, 255, 255, 42))) {
            moveTo(0.0, 231.0)
            curveTo(104.0, 231.0, 191.0, 350.0, 460.0, 285.0)
            quadTo(555.0, 239.0, 626.0, 257.0)
            curveTo(715.0, 190.0, 764.0, 251.0, 906.0, 207.0)
            quadTo(962.0, 181.0, 1004.0, 193.0)
            curveTo(1035.0, 136.0, 1105.0, 135.0, 1160.0, 156.0)
            lineTo(1160.0, 350.0)
            lineTo(0.0, 350.0)
        }
        path(Color.WHITE) {
            moveTo(0.0, 259.0)
            curveTo(105.0, 266.0, 168.0, 332.0, 366.0, 309.0)
            curveTo(527.0, 286.0, 560.0, 255.0, 717.0, 284.0)
            quadTo(793.0, 237.0, 873.0, 258.0)
            quadTo(951.0, 196.0, 1033.0, 226.0)
            quadTo(1109.0, 168.0, 1160.0, 184.0)
            lineTo(1160.0, 350.0)
            lineTo(0.0, 350.0)
        }
    }

    private companion object {
        const val HEIGHT = 350
    }
}
