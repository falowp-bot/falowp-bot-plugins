package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.CONTENT
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCardFrame.GAP
import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * 在画框中居中展示完整原图，留白由画框承担，不用纹理填满边界
 */
internal class BiliCardPhoto(private val source: BufferedImage, val width: Int, val height: Int) {
    fun draw(canvas: ImageCanvas, x: Int, y: Int) = canvas.image(source, x, y, width, height)
}

internal fun BufferedImage.fit(maxWidth: Int, maxHeight: Int): BiliCardPhoto {
    val scale = minOf(1.0, maxWidth.toDouble() / width, maxHeight.toDouble() / height)
    return BiliCardPhoto(this, (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
}

/**
 * 按各张图片的宽高比分配一行宽度，长图、小图单独限制高度
 */
internal fun gallery(pictures: List<BufferedImage>): List<BiliCardPhoto> {
    if (pictures.size <= 1) return pictures.map { it.fit(CONTENT, 1000) }
    val ratios = pictures.map { (it.width.toDouble() / it.height).coerceIn(0.75, 1.8) }
    val available = CONTENT - GAP * (pictures.size - 1)
    val row = available / ratios.sum()
    return pictures.mapIndexed { index, picture ->
        picture.fit((row * ratios[index]).toInt(), row.toInt())
    }
}
