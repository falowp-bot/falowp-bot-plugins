package com.blr19c.falowp.bot.plugins.image.spi

import com.blr19c.falowp.bot.plugins.image.ImageUtils.Format
import java.awt.image.BufferedImage

/**
 * 保留输入的原始形式，直到执行编辑任务时才交给原生引擎
 */
internal sealed interface ImageSource {
    class Encoded(val bytes: ByteArray) : ImageSource
    class Raster(val image: BufferedImage) : ImageSource
    class Svg(val bytes: ByteArray) : ImageSource
}

/**
 * 叠加或拼接时固定步骤，后续再修改原任务不会改变已提交的图层
 */
internal class EditPlan(val source: ImageSource, val steps: List<EditStep> = emptyList())

internal class EncodeOptions(
    val format: Format,
    val quality: Int,
    val compression: Int? = null,
    val maxBytes: Int? = null
)

/**
 * 在分配画布或渲染矢量图之前校验尺寸，允许窄而长的排行榜
 */
internal fun checkImageSize(width: Int, height: Int) {
    require(width in 1..32767 && height in 1..32767 && width.toLong() * height <= 64_000_000) {
        "图片单边须在1到32767之间，总像素不能超过6400万"
    }
}
