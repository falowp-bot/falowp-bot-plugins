package com.blr19c.falowp.bot.plugins.image.engine.codec

import com.blr19c.falowp.bot.plugins.image.ImageLogo
import com.blr19c.falowp.bot.plugins.image.QrErrorCorrection
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage

/**
 * 在目标画布上按整数像素绘制二维码，识别时只读取图片内容
 */
internal object QrCodeCodec {
    private val utf8 = mapOf(EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name())
    private val detect = mapOf(DecodeHintType.TRY_HARDER to true)
    private val pure = mapOf(DecodeHintType.PURE_BARCODE to true)

    private fun QrErrorCorrection.level() = when (this) {
        QrErrorCorrection.L -> ErrorCorrectionLevel.L
        QrErrorCorrection.M -> ErrorCorrectionLevel.M
        QrErrorCorrection.Q -> ErrorCorrectionLevel.Q
        QrErrorCorrection.H -> ErrorCorrectionLevel.H
    }

    fun draw(
        graphics: Graphics2D, content: String, size: Int, foreground: Color, background: Color?,
        margin: Int, logo: ImageLogo?, errorCorrection: QrErrorCorrection
    ) {
        checkImageSize(size, size)
        //最大版本的纯数字容量，其他编码和纠错等级由编码器进一步检查
        require(content.length in 1..7089) { "二维码内容为空或超出容量" }
        require(margin in 0..size / 2) { "二维码边距超出范围" }
        require(foreground.alpha > 0 && foreground != background) { "二维码前景必须可见且与背景不同" }
        val matrix = try {
            val hints = if (content.any { it.code > 127 }) utf8 else emptyMap()
            Encoder.encode(content, errorCorrection.level(), hints).matrix
        } catch (error: WriterException) {
            throw IllegalArgumentException("内容超出当前纠错等级的二维码容量", error)
        }
        val count = matrix.width
        val minimum = count + 2 * margin
        val unit = size / minimum
        require(unit > 0) { "当前内容和边距需要至少${minimum}像素的二维码" }
        val offset = (size - count * unit) / 2

        //中心留白按完整模块对齐，透明背景下也不覆盖原有画布
        val reserved = when {
            logo == null -> 0
            errorCorrection == QrErrorCorrection.H -> (count / 5) or 1
            else -> (count / 8) or 1
        }
        val start = (count - reserved) / 2
        val end = start + reserved
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        if (background != null) {
            graphics.color = background
            graphics.fillRect(0, 0, size, size)
        }
        graphics.color = foreground
        for (row in 0 until count) {
            //将相邻的深色模块合并为一次填充
            var run = -1
            for (column in 0..count) {
                val dark = column < count && matrix[column, row].toInt() == 1 &&
                        !(row in start until end && column in start until end)
                if (dark && run < 0) run = column
                if (!dark && run >= 0) {
                    graphics.fillRect(offset + run * unit, offset + row * unit, (column - run) * unit, unit)
                    run = -1
                }
            }
        }
        if (logo == null) return
        val box = reserved * unit
        val side = box - 2 * maxOf(1, box / 10)
        val image = logo.layer(side, side).image
        val left = offset + start * unit
        graphics.drawImage(image, left + (box - image.width) / 2, left + (box - image.height) / 2, null)
    }

    /**
     * 优先定位图片中的二维码，纯二维码图片可以直接采样
     * 透明图分别尝试白底和黑底，兼容浅色前景
     */
    fun read(image: BufferedImage): String? {
        val width = image.width
        val height = image.height
        checkImageSize(width, height)
        if (width < 21 || height < 21) return null
        val gray = ByteArray(width * height)
        val row = IntArray(width)
        var transparent = false
        for (white in listOf(true, false)) {
            for (y in 0 until height) {
                image.getRGB(0, y, width, 1, row, 0, width)
                for (x in row.indices) {
                    val pixel = row[x]
                    val alpha = pixel ushr 24
                    val luminance = ((pixel ushr 16 and 255) + 2 * (pixel ushr 8 and 255) + (pixel and 255)) / 4
                    if (alpha != 255) transparent = true
                    val value = if (white) 255 - (255 - luminance) * alpha / 255 else luminance * alpha / 255
                    gray[y * width + x] = value.toByte()
                }
            }
            val source = PlanarYUVLuminanceSource(gray, width, height, 0, 0, width, height, false)
            decode(source)?.let { return it }
            decode(source.invert())?.let { return it }
            if (!transparent) break
        }
        return null
    }

    private fun decode(source: LuminanceSource): String? {
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val reader = QRCodeReader()
        for (hints in listOf(detect, pure)) {
            try {
                return reader.decode(bitmap, hints).text
            } catch (_: ReaderException) {
                //未定位到二维码或内容校验失败，继续尝试其他采样方式
            }
        }
        return null
    }
}
