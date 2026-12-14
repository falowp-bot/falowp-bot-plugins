package com.blr19c.falowp.bot.plugins.image

import com.blr19c.falowp.bot.plugins.image.engine.svg.SvgDocument
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import java.awt.image.BufferedImage
import java.io.InputStream

/**
 * 可跨画布复用的标识，通过[ImageUtils.loadLogo]加载
 * 位图只解码一次，矢量图按绘制尺寸渲染。每个实例仅缓存最近使用的尺寸
 */
class ImageLogo internal constructor(private val render: (Int, Int) -> BufferedImage) {

    internal class Layer(val width: Int, val height: Int, val image: BufferedImage) {
        val png by lazy { ImageUtils.edit(image).encodePng(1) }
    }

    @Volatile
    private var cached: Layer? = null

    internal fun layer(width: Int, height: Int): Layer {
        checkImageSize(width, height)
        fun current() = cached?.takeIf { it.width == width && it.height == height }
        return current() ?: synchronized(this) {
            current() ?: Layer(width, height, render(width, height)).also { cached = it }
        }
    }

    /**
     * 等比适应指定区域，不添加留白，返回独立的编辑任务
     */
    @Suppress("unused")
    @JvmOverloads
    fun edit(width: Int, height: Int = width): ImageEdit = ImageUtils.edit(layer(width, height).image)

    companion object {
        private const val MAX_BYTES = 16 * 1024 * 1024

        /**
         * 内置 falowp-bot 标识，按目标尺寸渲染并复用
         */
        @JvmStatic
        val falowpBot = ImageLogo { width, height -> ImageUtils.logo(minOf(width, height)).toBufferedImage() }

        internal fun load(stream: InputStream): ImageLogo = stream.use { load(it.readNBytes(MAX_BYTES + 1)) }

        internal fun load(bytes: ByteArray): ImageLogo {
            require(bytes.size in 1..MAX_BYTES) { "标识内容为空或超过16 MiB" }
            if (!isRaster(bytes)) {
                val svg = SvgDocument.checked(bytes)
                return ImageLogo { width, height -> ImageUtils.svg(svg.bytes, width, height).toBufferedImage() }
            }
            val image = ImageUtils.edit(bytes).toBufferedImage()
            return ImageLogo { width, height ->
                if (width == image.width && height == image.height) image
                else ImageUtils.edit(image).fit(width, height).toBufferedImage()
            }
        }

        private fun isRaster(bytes: ByteArray): Boolean {
            fun matches(offset: Int, signature: String) =
                bytes.size >= offset + signature.length && signature.indices.all {
                    bytes[offset + it].toInt() and 255 == signature[it].code
                }
            return matches(0, "\u0089PNG\r\n\u001a\n") || matches(0, "\u00ff\u00d8\u00ff") ||
                    matches(0, "RIFF") && matches(8, "WEBP") || matches(0, "GIF87a") || matches(0, "GIF89a") ||
                    matches(0, "II*\u0000") || matches(0, "MM\u0000*") || matches(4, "ftypavif")
        }
    }
}
