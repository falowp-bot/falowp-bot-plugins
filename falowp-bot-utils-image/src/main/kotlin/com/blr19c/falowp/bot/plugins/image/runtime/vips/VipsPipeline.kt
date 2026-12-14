package com.blr19c.falowp.bot.plugins.image.runtime.vips

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.JoinAlign
import com.blr19c.falowp.bot.plugins.image.engine.render.ImageLayers
import com.blr19c.falowp.bot.plugins.image.engine.svg.SvgDocument
import com.blr19c.falowp.bot.plugins.image.spi.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.*
import java.lang.invoke.MethodHandle
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.*

/**
 * 单次编辑任务，所有中间图像随arena一起释放
 */
internal class VipsPipeline(private val ops: VipsOperations, private val arena: Arena) {

    private val out = arena.allocate(ADDRESS)
    private val end = MemorySegment.NULL

    private fun buffer(bytes: ByteArray) = arena.allocate(bytes.size.toLong()).copyFrom(MemorySegment.ofArray(bytes))

    private fun own(image: MemorySegment): MemorySegment {
        if (image == end) ops.checkResult(-1)
        return image.reinterpret(0, arena) { ops.unref.invoke(it) }
    }

    private fun result(status: Int): MemorySegment {
        ops.checkResult(status)
        return own(out.get(ADDRESS, 0))
    }

    private fun unary(operation: MethodHandle, image: MemorySegment, vararg args: Any): MemorySegment {
        return result(operation.invokeWithArguments(image, out, *args, end) as Int)
    }

    private fun isSvg(loader: MemorySegment): Boolean {
        if (loader == end) ops.checkResult(-1)
        return loader.reinterpret(128).getString(0).contains("svg", ignoreCase = true)
    }

    private fun svg(source: ImageSource.Svg): MemorySegment {
        val bytes = source.bytes
        val image = result(ops.svg.invoke(buffer(bytes), bytes.size.toLong(), out, end) as Int)
        checkImageSize(width(image), height(image))
        return image
    }

    /**
     * 按libvips实际选择的加载器分流，避免带前缀或压缩的SVG绕过文档校验
     */
    private fun decode(bytes: ByteArray, thumbnailSize: Int?): MemorySegment {
        val data = buffer(bytes)
        val length = data.byteSize()
        val loader = ops.findBufferLoader.invoke(data, length) as MemorySegment
        if (isSvg(loader)) {
            val image = svg(SvgDocument.checked(bytes))
            if (thumbnailSize == null) return image
            val thumbnail = apply(image, EditStep.Fit(thumbnailSize, thumbnailSize))
            checkImageSize(width(thumbnail), height(thumbnail))
            return thumbnail
        }
        if (thumbnailSize != null) return result(ops.thumbnail.invoke(data, length, out, thumbnailSize, end) as Int)
        val image = own(ops.open.invoke(data, length, arena.allocateFrom(""), end) as MemorySegment)
        return unary(ops.autorot, image)
    }

    fun open(bytes: ByteArray): MemorySegment = decode(bytes, null)

    fun thumbnail(bytes: ByteArray, size: Int): MemorySegment = decode(bytes, size)

    fun readPreview(path: Path, size: Int, square: Boolean): Preview? {
        val filename = arena.allocateFrom(path.toAbsolutePath().toString())
        val loader = ops.findLoader.invoke(filename) as MemorySegment
        if (loader == end) {
            ops.clearError.invoke()
            return null
        }
        if (isSvg(loader)) {
            val bytes = Files.newInputStream(path).use { it.readNBytes(SvgDocument.MAX_BYTES + 1) }
            val source = svg(SvgDocument.checked(bytes))
            val preview = if (square) {
                apply(apply(source, EditStep.Cover(size, size)), EditStep.Flatten(Color.WHITE))
            } else apply(source, EditStep.Fit(size, size))
            return Preview(toBufferedImage(preview), width(source), height(source))
        }
        val header = own(ops.openFile.invoke(filename, end) as MemorySegment)
        val rotated = (ops.orientation.invoke(header) as Int) in 5..8
        val w = if (rotated) height(header) else width(header)
        val h = if (rotated) width(header) else height(header)
        val edge = if (square) size else minOf(size, maxOf(w, h))
        val preview = result(ops.preview.invoke(filename, out, edge, arena.allocateFrom("height"), edge,
            arena.allocateFrom("crop"), if (square) 1 else 0, end) as Int)
        val image = if (square) apply(preview, EditStep.Flatten(Color.WHITE)) else preview
        return Preview(toBufferedImage(image), w, h)
    }

    fun toBufferedImage(input: MemorySegment): BufferedImage {
        val rgb = unary(ops.colourspace, input, SRGB)
        checkImageSize(width(rgb), height(rgb))
        val alpha = hasAlpha(rgb)
        val bands = if (alpha) 4 else 3
        val length = arena.allocate(JAVA_LONG)
        val data = ops.pixels.invoke(unary(ops.cast, rgb, UCHAR), length) as MemorySegment
        if (data == end) ops.checkResult(-1)
        try {
            val memory = data.reinterpret(length.get(JAVA_LONG, 0))
            val image = BufferedImage(width(rgb), height(rgb), if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
            val dest = (image.raster.dataBuffer as DataBufferInt).data
            check(memory.byteSize() == dest.size.toLong() * bands)
            val row = ByteArray(image.width * bands)
            for (y in 0 until image.height) {
                MemorySegment.copy(memory, JAVA_BYTE, y.toLong() * row.size, row, 0, row.size)
                for (x in 0 until image.width) {
                    val i = x * bands
                    val a = if (alpha) row[i + 3].toInt() else -1
                    dest[y * image.width + x] = (a shl 24) or ((row[i].toInt() and 255) shl 16) or
                            ((row[i + 1].toInt() and 255) shl 8) or (row[i + 2].toInt() and 255)
                }
            }
            return image
        } finally {
            ops.free.invoke(data)
        }
    }

    fun render(plan: EditPlan): MemorySegment {
        val image = when (val source = plan.source) {
            is ImageSource.Encoded -> open(source.bytes)
            is ImageSource.Raster -> raster(source.image)
            is ImageSource.Svg -> svg(source)
        }
        return plan.steps.fold(image, ::apply)
    }

    private fun raster(image: BufferedImage, alpha: Boolean = image.colorModel.hasAlpha()): MemorySegment {
        val bands = if (alpha) 4 else 3
        val memory = RasterPixels.copy(image, bands, arena)
        val input = own(ops.fromPixels.invoke(memory, memory.byteSize(), image.width, image.height, bands, UCHAR) as MemorySegment)
        return unary(ops.copy, input, arena.allocateFrom("interpretation"), SRGB)
    }

    fun writeJpeg(image: BufferedImage, path: Path, quality: Int) {
        val input = raster(image, false)
        ops.checkResult(ops.jpegSave.invoke(input, arena.allocateFrom(path.toAbsolutePath().toString()),
            arena.allocateFrom("Q"), quality, end) as Int)
    }

    private fun width(image: MemorySegment) = ops.width.invoke(image) as Int
    private fun height(image: MemorySegment) = ops.height.invoke(image) as Int
    private fun hasAlpha(image: MemorySegment) = (ops.hasAlpha.invoke(image) as Int) != 0

    fun info(image: MemorySegment) = ImageUtils.Info(width(image), height(image), hasAlpha(image))

    private fun resize(image: MemorySegment, x: Double, y: Double, kernel: Int = LANCZOS3) =
        unary(ops.resize, image, x, arena.allocateFrom("vscale"), y, arena.allocateFrom("kernel"), kernel)

    private fun withAlpha(image: MemorySegment) = if (hasAlpha(image)) image else unary(ops.addAlpha, image)

    //调色只作用于颜色通道，避免透明区域变成实色
    private fun colors(image: MemorySegment, transform: (MemorySegment) -> MemorySegment): MemorySegment {
        val rgb = unary(ops.colourspace, image, SRGB)
        if (!hasAlpha(rgb)) return transform(rgb)
        val n = arena.allocateFrom("n")
        val color = unary(ops.extract, rgb, 0, n, 3)
        val alpha = unary(ops.extract, rgb, 3, n, 1)
        return result(ops.bandjoin.invoke(transform(color), alpha, out, end) as Int)
    }

    fun apply(image: MemorySegment, step: EditStep): MemorySegment = when (step) {
        is EditStep.Resize -> resize(image, step.width.toDouble() / width(image), step.height.toDouble() / height(image))
        is EditStep.Fit -> {
            val scale = minOf(step.width.toDouble() / width(image), step.height.toDouble() / height(image))
            resize(image, scale, scale)
        }
        is EditStep.Cover -> {
            val scale = maxOf(step.width.toDouble() / width(image), step.height.toDouble() / height(image))
            val scaled = resize(image, scale, scale)
            unary(ops.crop, scaled, (width(scaled) - step.width) / 2, (height(scaled) - step.height) / 2, step.width, step.height)
        }
        is EditStep.Crop -> {
            require(step.width <= width(image) - step.x && step.height <= height(image) - step.y) { "裁剪范围超出图片" }
            unary(ops.crop, image, step.x, step.y, step.width, step.height)
        }
        is EditStep.Rotate -> {
            val angle = (step.degrees % 360 + 360) % 360
            if (angle % 90 == 0.0) unary(ops.rot, image, (angle / 90).toInt())
            else unary(ops.rotate, withAlpha(image), angle)
        }
        EditStep.FlipHorizontal -> unary(ops.flip, image, 0)
        EditStep.FlipVertical -> unary(ops.flip, image, 1)
        is EditStep.Pad -> unary(ops.pad, withAlpha(image), step.left, step.top,
            Math.addExact(width(image), Math.addExact(step.left, step.right)),
            Math.addExact(height(image), Math.addExact(step.top, step.bottom)))
        EditStep.Grayscale -> unary(ops.colourspace, image, GRAY)
        EditStep.Invert -> colors(image) { unary(ops.invert, it) }
        is EditStep.Adjust -> colors(image) {
            val adjusted = unary(ops.linear, it, step.contrast, step.brightness + 128 * (1 - step.contrast))
            unary(ops.cast, adjusted, UCHAR)
        }
        is EditStep.Threshold -> colors(image) {
            unary(ops.threshold, unary(ops.colourspace, it, GRAY), GREATER_OR_EQUAL, step.level.toDouble())
        }
        is EditStep.Flatten -> {
            val rgb = unary(ops.colourspace, image, SRGB)
            if (hasAlpha(rgb)) {
                val color = step.color
                val values = arena.allocateFrom(JAVA_DOUBLE, color.red.toDouble(), color.green.toDouble(), color.blue.toDouble())
                val background = ops.arrayDouble.invoke(values, 3) as MemorySegment
                try {
                    unary(ops.flatten, rgb, arena.allocateFrom("background"), background)
                } finally {
                    ops.areaUnref.invoke(background)
                }
            } else rgb
        }
        is EditStep.Tint -> colors(image) {
            val lch = unary(ops.colourspace, it, LCH)
            val factors = arena.allocateFrom(JAVA_DOUBLE, 1.0, step.saturation, 1.0)
            val offsets = arena.allocateFrom(JAVA_DOUBLE, 0.0, 0.0, step.hue % 360)
            unary(ops.colourspace, unary(ops.linearBands, lch, factors, offsets, 3), SRGB)
        }
        is EditStep.Opacity -> {
            val rgba = withAlpha(unary(ops.colourspace, image, SRGB))
            val factors = arena.allocateFrom(JAVA_DOUBLE, 1.0, 1.0, 1.0, step.factor)
            val offsets = arena.allocateFrom(JAVA_DOUBLE, 0.0, 0.0, 0.0, 0.0)
            unary(ops.cast, unary(ops.linearBands, rgba, factors, offsets, 4), UCHAR)
        }
        is EditStep.Blur -> unary(ops.blur, image, step.sigma)
        EditStep.Sharpen -> unary(ops.sharpen, image)
        is EditStep.Median -> unary(ops.median, image, step.size, step.size, step.size * step.size / 2)
        is EditStep.Pixelate -> {
            val w = width(image)
            val h = height(image)
            val cols = (w.toDouble() / step.blockSize).roundToInt().coerceAtLeast(1)
            val rows = (h.toDouble() / step.blockSize).roundToInt().coerceAtLeast(1)
            val small = resize(image, cols.toDouble() / w, rows.toDouble() / h)
            resize(small, w.toDouble() / cols, h.toDouble() / rows, NEAREST)
        }
        is EditStep.Overlay -> composite(image, render(step.image), OVER, step.x, step.y)
        is EditStep.Join -> join(image, step)
        is EditStep.Mask -> {
            val layer = render(step.image)
            require(width(layer) == width(image) && height(layer) == height(image)) { "蒙版尺寸必须与图片一致" }
            val mask = if (hasAlpha(layer)) layer else {
                val gray = unary(ops.colourspace, layer, GRAY)
                result(ops.bandjoin.invoke(gray, gray, out, end) as Int)
            }
            composite(image, mask, DEST_IN)
        }
        is EditStep.Round -> round(image, step.radius.toDouble())
        EditStep.Circle -> {
            val size = min(width(image), height(image))
            round(unary(ops.crop, image, (width(image) - size) / 2, (height(image) - size) / 2, size, size), size / 2.0)
        }
        is EditStep.Border -> composite(image, raster(ImageLayers.border(width(image), height(image), step)), OVER)
        is EditStep.Gradient -> composite(image, raster(ImageLayers.paint(width(image), height(image), step.paint)), ATOP)
        is EditStep.Shadow -> shadow(image, step)
    }

    private fun composite(base: MemorySegment, layer: MemorySegment, mode: Int, x: Int = 0, y: Int = 0) =
        result(ops.overlay.invoke(base, layer, out, mode, arena.allocateFrom("x"), x,
            arena.allocateFrom("y"), y, end) as Int)

    private fun round(image: MemorySegment, radius: Double): MemorySegment =
        composite(image, raster(ImageLayers.round(width(image), height(image), radius)), DEST_IN)

    private fun shadow(image: MemorySegment, step: EditStep.Shadow): MemorySegment {
        val margin = ceil(step.sigma * 3).toInt()
        val x = max(0, margin - step.x)
        val y = max(0, margin - step.y)
        val w = Math.addExact(width(image), x + max(0, margin + step.x))
        val h = Math.addExact(height(image), y + max(0, margin + step.y))
        checkImageSize(w, h)
        val rgba = withAlpha(unary(ops.colourspace, image, SRGB))
        val color = step.color
        val factors = arena.allocateFrom(JAVA_DOUBLE, 0.0, 0.0, 0.0, color.alpha / 255.0)
        val offsets = arena.allocateFrom(JAVA_DOUBLE, color.red.toDouble(), color.green.toDouble(), color.blue.toDouble(), 0.0)
        val padded = unary(ops.pad, rgba, x + step.x, y + step.y, w, h)
        val blurred = unary(ops.blur, padded, step.sigma)
        val layer = unary(ops.cast, unary(ops.linearBands, blurred, factors, offsets, 4), UCHAR)
        return composite(layer, rgba, OVER, x, y)
    }

    private fun join(image: MemorySegment, step: EditStep.Join): MemorySegment {
        fun normalize(input: MemorySegment) = withAlpha(unary(ops.colourspace, input, SRGB))
        val images = listOf(normalize(image)) + step.images.map { normalize(render(it)) }
        val extent = images.maxOf { if (step.vertical) width(it) else height(it) }
        val length = images.sumOf { (if (step.vertical) height(it) else width(it)).toLong() } +
                step.gap.toLong() * (images.size - 1)
        checkImageSize(extent, Math.toIntExact(length))
        //一次计算全组的对齐基准，避免逐张居中时累积奇数像素的舍入误差
        fun alignLayer(layer: MemorySegment): MemorySegment {
            val gap = extent - if (step.vertical) width(layer) else height(layer)
            if (gap == 0) return layer
            val offset = when (step.align) {
                JoinAlign.START -> 0
                JoinAlign.CENTER -> gap / 2
                JoinAlign.END -> gap
            }
            return if (step.vertical) unary(ops.pad, layer, offset, 0, extent, height(layer))
            else unary(ops.pad, layer, 0, offset, width(layer), extent)
        }
        return images.map(::alignLayer).reduce { first, second ->
            result(ops.join.invoke(first, second, out, if (step.vertical) 1 else 0, arena.allocateFrom("expand"), 1,
                arena.allocateFrom("shim"), step.gap, end) as Int)
        }
    }

    fun encode(image: MemorySegment, options: EncodeOptions): ByteArray {
        val limit = options.maxBytes
        var quality = options.quality
        var current = image
        while (true) {
            val bytes = encode(current, options.format, quality, options.compression)
            if (limit == null || bytes.size <= limit) return bytes
            if (quality > 40 && options.format in listOf(ImageUtils.Format.JPEG, ImageUtils.Format.WEBP, ImageUtils.Format.AVIF)) {
                quality = max(40, quality - 15)
                continue
            }
            val w = width(current)
            val h = height(current)
            require(w > 1 || h > 1) { "无法满足指定的文件大小限制" }
            val scale = min(0.85, sqrt(limit.toDouble() / bytes.size))
            val targetWidth = max(1, (w * scale).toInt())
            val targetHeight = max(1, (h * scale).toInt())
            current = resize(image, targetWidth.toDouble() / width(image), targetHeight.toDouble() / height(image))
        }
    }

    private fun encode(image: MemorySegment, format: ImageUtils.Format, quality: Int, compression: Int?): ByteArray {
        val suffix = when (format) {
            ImageUtils.Format.JPEG -> ".jpg[Q=$quality]"
            ImageUtils.Format.WEBP -> ".webp[Q=$quality]"
            ImageUtils.Format.PNG -> if (compression == null) ".png" else ".png[compression=$compression]"
            ImageUtils.Format.GIF -> ".gif"
            ImageUtils.Format.TIFF -> ".tif[compression=deflate]"
            ImageUtils.Format.AVIF -> ".avif[Q=$quality]"
        }
        val length = arena.allocate(JAVA_LONG)
        ops.checkResult(ops.encode.invoke(image, arena.allocateFrom(suffix), out, length, end) as Int)
        val bytes = out.get(ADDRESS, 0)
        return try {
            bytes.reinterpret(length.get(JAVA_LONG, 0)).toArray(JAVA_BYTE)
        } finally {
            ops.free.invoke(bytes)
        }
    }

    private companion object {
        const val SRGB = 22
        const val LCH = 19
        const val GRAY = 1
        const val UCHAR = 0
        const val GREATER_OR_EQUAL = 5
        const val OVER = 2
        const val ATOP = 5
        const val DEST_IN = 8
        const val NEAREST = 0
        const val LANCZOS3 = 5
    }
}
