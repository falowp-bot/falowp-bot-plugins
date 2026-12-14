package com.blr19c.falowp.bot.plugins.image.core

import com.blr19c.falowp.bot.plugins.image.ImageUtils.Format
import com.blr19c.falowp.bot.plugins.image.spi.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import javax.imageio.ImageIO

/**
 * 按操作选择图像引擎，只在原生库加载失败时尝试备用实现
 */
internal class ImageCore(
    private val loadProcessor: () -> ProcessingEngine,
    private val loadThumbnail: () -> ThumbnailEngine,
    private val loadPreview: () -> PreviewDecoder,
    private val loadJpeg: () -> JpegEncoder,
    private val fallbackThumbnail: ThumbnailEngine,
    private val fallbackPreview: PreviewDecoder,
    private val fallbackJpeg: JpegEncoder,
    private val requireNative: () -> Boolean,
    renderer: RasterRenderer,
    feature: ColorFeature,
    similarity: ColorSimilarity,
    png: PngEncoder
) : RasterRenderer by renderer, ColorFeature by feature, ColorSimilarity by similarity, PngEncoder by png,
    PreviewDecoder, JpegEncoder {

    private val logger = System.getLogger(ImageCore::class.java.name)
    private val preview by lazy { select(loadPreview) { fallbackPreview } }
    private val jpeg by lazy { select(loadJpeg) { fallbackJpeg } }

    //纯文字和画布直接输出PNG时，保留无原生库环境下的ImageIO编码能力
    private val rasterPng: (EditPlan, EncodeOptions) -> ByteArray by lazy {
        select({ loadProcessor()::process }) {
            { plan, _ ->
                val output = ByteArrayOutputStream()
                check(ImageIO.write((plan.source as ImageSource.Raster).image, "png", output))
                output.toByteArray()
            }
        }
    }

    fun warmUp() {
        val _ = loadProcessor()
    }

    fun thumbnail(bytes: ByteArray, size: Int, format: Format, quality: Int): ByteArray {
        val engine = select(loadThumbnail) { fallbackThumbnail.takeIf { it.supports(bytes, format) } }
        return engine.thumbnail(bytes, size, format, quality)
    }

    fun process(plan: EditPlan, options: EncodeOptions): ByteArray {
        if (plan.source is ImageSource.Raster && plan.steps.isEmpty() && options.format == Format.PNG &&
            options.compression == null && options.maxBytes == null) {
            return rasterPng(plan, options)
        }
        return loadProcessor().process(plan, options)
    }

    fun raster(plan: EditPlan) = loadProcessor().raster(plan)

    fun info(plan: EditPlan) = loadProcessor().info(plan)

    override fun readPreview(path: Path, size: Int, square: Boolean) = preview.readPreview(path, size, square)

    override fun writeJpeg(image: BufferedImage, output: Path, quality: Int) = jpeg.writeJpeg(image, output, quality)

    private fun <T : Any> select(load: () -> T, fallback: () -> T?): T {
        val cause = try {
            return load()
        } catch (e: LinkageError) {
            e
        } catch (e: Exception) {
            e
        }
        val engine = if (requireNative()) null else fallback()
        if (engine == null) throw IllegalStateException("加载原生图像引擎失败", cause)
        logger.log(System.Logger.Level.WARNING, "加载原生图像引擎失败，使用备用引擎", cause)
        return engine
    }
}
