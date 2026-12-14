package com.blr19c.falowp.bot.plugins.image

import com.blr19c.falowp.bot.plugins.image.engine.codec.QrCodeCodec
import com.blr19c.falowp.bot.plugins.image.engine.render.FalowpBotLogo
import com.blr19c.falowp.bot.plugins.image.engine.render.TextWatermark
import java.awt.*
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * 单张图片的绘制上下文，坐标和长度以像素为单位
 * 裁剪、变换和透明度只作用于各自的绘制块
 */
@Suppress("unused")
class ImageCanvas private constructor(val width: Int, val height: Int, private val graphics: Graphics2D) {

    /**
     * 用颜色或渐变替换背景，透明色可清空画布
     */
    fun background(color: Paint) {
        val old = graphics.composite
        graphics.composite = AlphaComposite.Src.derive((old as AlphaComposite).alpha)
        graphics.paint = color
        graphics.fillRect(0, 0, width, height)
        graphics.composite = old
    }

    /**
     * 等比缩放背景图片并居中裁剪
     */
    fun background(image: BufferedImage) {
        val scale = maxOf(width.toDouble() / image.width, height.toDouble() / image.height)
        val w = kotlin.math.ceil(image.width * scale).toInt()
        val h = kotlin.math.ceil(image.height * scale).toInt()
        image(image, (width - w) / 2, (height - h) / 2, w, h)
    }

    /**
     * 创建从起点到终点的线性渐变
     */
    fun linearGradient(x1: Int, y1: Int, x2: Int, y2: Int, start: Color, end: Color): LinearGradientPaint =
        LinearGradientPaint(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), floatArrayOf(0f, 1f), arrayOf(start, end))

    /**
     * 创建从圆心到边缘的径向渐变
     */
    fun radialGradient(x: Int, y: Int, radius: Int, start: Color, end: Color): RadialGradientPaint =
        RadialGradientPaint(x.toFloat(), y.toFloat(), radius.toFloat(), floatArrayOf(0f, 1f), arrayOf(start, end))

    /**
     * 绘制矩形或圆角矩形，fill和stroke可以分别省略
     */
    fun rect(
        x: Int, y: Int, width: Int, height: Int, fill: Paint? = null, radius: Int = 0,
        stroke: Paint? = null, strokeWidth: Float = 1f
    ) {
        require(width >= 0 && height >= 0 && radius >= 0)
        if (radius == 0 && stroke == null && fill != null) {
            graphics.paint = fill
            graphics.fillRect(x, y, width, height)
            return
        }
        val shape = if (radius == 0) Rectangle(x, y, width, height) else RoundRectangle2D.Double(
            x.toDouble(), y.toDouble(), width.toDouble(), height.toDouble(), 2.0 * radius, 2.0 * radius
        )
        path(shape, fill, stroke, strokeWidth)
    }

    /**
     * 以指定圆心和半径绘制圆形
     */
    fun circle(x: Int, y: Int, radius: Int, fill: Paint? = null, stroke: Paint? = null, strokeWidth: Float = 1f) {
        require(radius >= 0)
        path(Ellipse2D.Double(x - radius.toDouble(), y - radius.toDouble(), radius * 2.0, radius * 2.0), fill, stroke, strokeWidth)
    }

    /**
     * 在指定矩形内绘制椭圆
     */
    fun ellipse(
        x: Int, y: Int, width: Int, height: Int, fill: Paint? = null, stroke: Paint? = null, strokeWidth: Float = 1f
    ) {
        require(width >= 0 && height >= 0)
        path(Ellipse2D.Double(x.toDouble(), y.toDouble(), width.toDouble(), height.toDouble()), fill, stroke, strokeWidth)
    }

    /**
     * 绘制直线，dash交替指定实线段与空白段的长度
     */
    fun line(x1: Int, y1: Int, x2: Int, y2: Int, color: Paint, width: Float = 1f, dash: FloatArray? = null) {
        graphics.paint = color
        graphics.stroke = if (dash == null) BasicStroke(width)
        else BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10f, dash, 0f)
        graphics.drawLine(x1, y1, x2, y2)
    }

    /**
     * 填充或描边任意Java2D图形
     */
    fun path(shape: Shape, fill: Paint? = null, stroke: Paint? = null, strokeWidth: Float = 1f) {
        require(fill != null || stroke != null) { "请指定填充或描边" }
        if (fill != null) {
            graphics.paint = fill
            graphics.fill(shape)
        }
        if (stroke != null) {
            graphics.paint = stroke
            graphics.stroke = BasicStroke(strokeWidth)
            graphics.draw(shape)
        }
    }

    /**
     * 通过直线及贝塞尔曲线构建路径
     */
    fun path(fill: Paint? = null, stroke: Paint? = null, strokeWidth: Float = 1f, build: Path2D.Double.() -> Unit) {
        path(Path2D.Double().apply(build), fill, stroke, strokeWidth)
    }

    /**
     * 从指定左上角绘制文字，按maxWidth对齐并返回实际排版尺寸
     *
     * @param lineSpacing 行间额外留白，单位为像素
     * @param letterSpacing 字间额外留白，单位为像素
     * @param fallback 主字体缺字时依次尝试的备用字体，最后使用系统逻辑字体
     */
    fun text(
        text: String,
        x: Int,
        y: Int,
        font: Font = defaultFont,
        color: Paint = Color.BLACK,
        maxWidth: Int? = null,
        maxLines: Int = Int.MAX_VALUE,
        overflow: TextOverflow = TextOverflow.CLIP,
        align: TextAlign = TextAlign.LEFT,
        lineSpacing: Int = 0,
        letterSpacing: Double = 0.0,
        fallback: List<Font> = emptyList()
    ): TextMetrics {
        val block = TextWatermark.block(text, font, maxWidth, maxLines, overflow, lineSpacing, letterSpacing, fallback)
        graphics.paint = color
        if (maxWidth != null && block.metrics.width > maxWidth) {
            draw {
                clipRect(x, y, maxWidth, block.metrics.height)
                block.draw(this, x, y, maxWidth, align)
            }
        } else block.draw(graphics, x, y, maxWidth, align)
        return block.metrics
    }

    /**
     * 直接绘制内存图片，仅指定宽度或高度时等比缩放
     */
    fun image(image: BufferedImage, x: Int, y: Int, width: Int? = null, height: Int? = null) {
        require((width == null || width > 0) && (height == null || height > 0))
        val ratio = image.width.toDouble() / image.height
        val w = width ?: height?.let { (it * ratio).roundToInt().coerceAtLeast(1) } ?: image.width
        val h = height ?: width?.let { (it / ratio).roundToInt().coerceAtLeast(1) } ?: image.height
        graphics.drawImage(image, x, y, w, h, null)
    }

    /**
     * 与编辑任务共用解码和方向校正，按校正后的尺寸绘制
     */
    fun image(bytes: ByteArray, x: Int, y: Int, width: Int? = null, height: Int? = null) {
        image(ImageUtils.edit(bytes), x, y, width, height)
    }

    /**
     * 直接绘制编辑结果，无需先编码为图片文件
     */
    fun image(image: ImageEdit, x: Int, y: Int, width: Int? = null, height: Int? = null) {
        val source = image.toBufferedImage()
        image(source, x, y, width, height)
    }

    /**
     * 从指定左上角直接绘制二维码，参数与[ImageUtils.qrCode]一致
     * 背景为null时保留画布底色，边距以二维码模块数计
     */
    fun qrCode(
        content: String,
        x: Int,
        y: Int,
        size: Int,
        foreground: Color = Color.BLACK,
        background: Color? = Color.WHITE,
        margin: Int = 4,
        logo: ImageLogo? = null,
        errorCorrection: QrErrorCorrection = if (logo == null) QrErrorCorrection.M else QrErrorCorrection.H
    ) = draw {
        translate(x, y)
        QrCodeCodec.draw(this, content, size, foreground, background, margin, logo, errorCorrection)
    }

    /**
     * 绘制 falowp-bot 标识，常用尺寸复用已解码的透明图片
     */
    fun logo(x: Int, y: Int, size: Int) {
        if (size <= 512) image(FalowpBotLogo.raster, x, y, size, size)
        else image(ImageUtils.logo(size), x, y)
    }

    /**
     * 在指定区域内居中绘制标识，保持宽高比，不裁切
     */
    fun logo(logo: ImageLogo, x: Int, y: Int, width: Int, height: Int = width) {
        val source = logo.layer(width, height).image
        image(source, x + (width - source.width) / 2, y + (height - source.height) / 2)
    }

    private inline fun scoped(transform: Graphics2D.() -> Unit, block: ImageCanvas.() -> Unit) {
        val copy = graphics.create() as Graphics2D
        try {
            copy.transform()
            ImageCanvas(width, height, copy).block()
        } finally {
            copy.dispose()
        }
    }

    /**
     * 在指定形状内绘制
     */
    fun clip(shape: Shape, block: ImageCanvas.() -> Unit) = scoped({ clip(shape) }, block)

    /**
     * 在矩形内绘制
     */
    fun clip(x: Int, y: Int, width: Int, height: Int, block: ImageCanvas.() -> Unit) =
        clip(Rectangle(x, y, width, height), block)

    /**
     * 移动局部坐标原点
     */
    fun translate(x: Int, y: Int, block: ImageCanvas.() -> Unit) = scoped({ translate(x, y) }, block)

    /**
     * 围绕指定中心顺时针旋转，角度以度为单位
     */
    fun rotate(degrees: Double, x: Int = 0, y: Int = 0, block: ImageCanvas.() -> Unit) =
        scoped({ rotate(Math.toRadians(degrees), x.toDouble(), y.toDouble()) }, block)

    /**
     * 缩放局部坐标
     */
    fun scale(x: Double, y: Double = x, block: ImageCanvas.() -> Unit) = scoped({ scale(x, y) }, block)

    /**
     * 将块内每次绘制的不透明度乘以factor
     */
    fun opacity(factor: Double, block: ImageCanvas.() -> Unit) = scoped({
        require(factor in 0.0..1.0)
        composite = AlphaComposite.SrcOver.derive((composite as AlphaComposite).alpha * factor.toFloat())
    }, block)

    /**
     * 直接使用Graphics2D，绘制结束后恢复原来的绘图状态
     */
    fun draw(block: Graphics2D.() -> Unit) {
        val copy = graphics.create() as Graphics2D
        try {
            copy.block()
        } finally {
            copy.dispose()
        }
    }

    internal companion object {
        private val defaultFont by lazy { ImageUtils.font() }

        fun render(image: BufferedImage, antialias: Boolean, draw: ImageCanvas.() -> Unit) {
            val graphics = image.createGraphics()
            try {
                TextWatermark.configure(graphics)
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    if (antialias) RenderingHints.VALUE_ANTIALIAS_ON else RenderingHints.VALUE_ANTIALIAS_OFF)
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                ImageCanvas(image.width, image.height, graphics).draw()
            } finally {
                graphics.dispose()
            }
        }
    }
}
