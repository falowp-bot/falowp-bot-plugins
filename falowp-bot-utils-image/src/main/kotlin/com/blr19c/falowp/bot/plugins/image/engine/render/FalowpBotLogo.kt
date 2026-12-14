package com.blr19c.falowp.bot.plugins.image.engine.render

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import javax.imageio.ImageIO

/**
 * falowp-bot 标识，内置位图按需加载，避免重复解码
 */
internal object FalowpBotLogo {
    private fun resource(extension: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream("/image/falowp-bot.$extension")).use { it.readBytes() }

    val svg by lazy { resource("svg").decodeToString() }
    private val png by lazy { resource("png") }
    private val jpeg by lazy { resource("jpg") }
    private val webp by lazy { resource("webp") }
    val raster by lazy { checkNotNull(ImageIO.read(png.inputStream())) }

    fun bytes(format: ImageUtils.Format): ByteArray = when (format) {
        ImageUtils.Format.PNG -> png.copyOf()
        ImageUtils.Format.JPEG -> jpeg.copyOf()
        ImageUtils.Format.WEBP -> webp.copyOf()
        else -> ImageUtils.logo().encode(format)
    }
}
