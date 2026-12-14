package com.blr19c.falowp.bot.plugins.image

import com.blr19c.falowp.bot.plugins.image.engine.svg.SvgDocument
import com.blr19c.falowp.bot.plugins.image.engine.svg.SvgText
import org.w3c.dom.Element
import java.awt.Font
import java.util.Base64

@DslMarker
annotation class SvgDsl

/**
 * SVG元素样式，颜色可使用CSS颜色或渐变定义返回的引用
 */
@SvgDsl
class SvgStyle internal constructor(private val element: Element) {
    var fill: String? = null
    var stroke: String? = null
    var strokeWidth: Number? = null
    var opacity: Double? = null
    var radius: Int? = null
    var fontFamily: String? = null
    var fontSize: Int? = null
    var fontWeight: Int? = null
    var textAnchor: String? = null
    var clipPath: String? = null
    var transform: String? = null
    var font: Font? = null

    internal fun applyStyle() {
        fun attribute(name: String, value: Any?) {
            if (value != null) element.setAttribute(name, value.toString())
        }
        opacity?.let { require(it in 0.0..1.0) }
        radius?.let { require(it >= 0) }
        fontSize?.let { require(it > 0) }
        attribute("fill", fill)
        attribute("stroke", stroke)
        attribute("stroke-width", strokeWidth)
        attribute("opacity", opacity)
        attribute("rx", radius)
        attribute("font-family", fontFamily)
        attribute("font-size", fontSize)
        attribute("font-weight", fontWeight)
        attribute("text-anchor", textAnchor)
        attribute("clip-path", clipPath)
        attribute("transform", transform)
        font?.let {
            require(element.localName == "text")
            SvgText.replace(element, it)
        }
    }
}

/**
 * 构建SVG文档，文本和属性由XML序列化器统一转义
 */
@SvgDsl
@Suppress("unused")
class SvgCanvas internal constructor(private val parent: Element) {
    private fun node(name: String, vararg attributes: Pair<String, Any>): Element {
        val element = parent.ownerDocument.createElementNS(SvgDocument.NS, name)
        for ([key, value] in attributes) element.setAttribute(key, value.toString())
        parent.appendChild(element)
        return element
    }

    private fun Element.style(block: SvgStyle.() -> Unit) {
        SvgStyle(this).apply(block).applyStyle()
    }

    fun rect(x: Int, y: Int, width: Int, height: Int, style: SvgStyle.() -> Unit = {}) {
        node("rect", "x" to x, "y" to y, "width" to width, "height" to height).style(style)
    }

    fun circle(x: Int, y: Int, radius: Int, style: SvgStyle.() -> Unit = {}) {
        node("circle", "cx" to x, "cy" to y, "r" to radius).style(style)
    }

    fun ellipse(x: Int, y: Int, rx: Int, ry: Int, style: SvgStyle.() -> Unit = {}) {
        node("ellipse", "cx" to x, "cy" to y, "rx" to rx, "ry" to ry).style(style)
    }

    fun line(x1: Int, y1: Int, x2: Int, y2: Int, style: SvgStyle.() -> Unit = {}) {
        node("line", "x1" to x1, "y1" to y1, "x2" to x2, "y2" to y2).style(style)
    }

    fun path(d: String, style: SvgStyle.() -> Unit = {}) {
        node("path", "d" to d).style(style)
    }

    /**
     * 按SVG坐标绘制文字，y为基线位置
     */
    fun text(text: String, x: Int, y: Int, style: SvgStyle.() -> Unit = {}) {
        val element = node("text", "x" to x, "y" to y)
        element.textContent = text
        element.style(style)
    }

    /**
     * 将PNG、JPEG或WebP嵌入SVG，WebP在校验后统一转换为PNG
     */
    fun image(bytes: ByteArray, x: Int, y: Int, width: Int, height: Int, style: SvgStyle.() -> Unit = {}) {
        require(bytes.size in 1..12 * 1024 * 1024)
        val type = when (bytes[0].toInt() and 255) {
            0x89 -> "png"
            0xff -> "jpeg"
            0x52 -> "webp"
            else -> throw IllegalArgumentException("内嵌图片仅支持PNG、JPEG和WebP")
        }
        val data = "data:image/$type;base64," + Base64.getEncoder().encodeToString(bytes)
        node("image", "x" to x, "y" to y, "width" to width, "height" to height, "href" to data).style(style)
    }

    /**
     * 嵌入 falowp-bot 透明标识，与画布使用相同的左上角坐标
     */
    fun logo(x: Int, y: Int, size: Int, style: SvgStyle.() -> Unit = {}) {
        require(size > 0)
        image(ImageUtils.logoBytes(), x, y, size, size, style)
    }

    /**
     * 等比居中嵌入已加载的标识，复用同一尺寸的透明图片
     */
    fun logo(logo: ImageLogo, x: Int, y: Int, width: Int, height: Int = width, style: SvgStyle.() -> Unit = {}) {
        val layer = logo.layer(width, height)
        image(layer.png, x + (width - layer.image.width) / 2, y + (height - layer.image.height) / 2,
            layer.image.width, layer.image.height, style)
    }

    /**
     * 按局部坐标组织元素，可同时指定裁剪区域
     */
    fun group(x: Int = 0, y: Int = 0, clipPath: String? = null, block: SvgCanvas.() -> Unit) {
        val group = node("g", "transform" to "translate($x $y)")
        if (clipPath != null) group.setAttribute("clip-path", clipPath)
        SvgCanvas(group).block()
    }

    private fun definition(name: String, id: String, block: SvgCanvas.() -> Unit): String {
        require(id.matches(Regex("[A-Za-z_][A-Za-z0-9_.-]*"))) { "无效的SVG标识" }
        val definition = SvgCanvas(node("defs")).node(name, "id" to id)
        SvgCanvas(definition).block()
        return "url(#$id)"
    }

    /**
     * 定义裁剪路径，返回可赋给clipPath的引用
     */
    fun clip(id: String, block: SvgCanvas.() -> Unit): String = definition("clipPath", id, block)

    /**
     * 定义线性渐变，坐标相对于元素边界
     */
    fun linearGradient(
        id: String, x1: String = "0%", y1: String = "0%", x2: String = "100%", y2: String = "0%",
        block: SvgStops.() -> Unit
    ): String = definition("linearGradient", id) {
        parent.setAttribute("x1", x1)
        parent.setAttribute("y1", y1)
        parent.setAttribute("x2", x2)
        parent.setAttribute("y2", y2)
        SvgStops(parent).block()
    }

    /**
     * 定义径向渐变
     */
    fun radialGradient(id: String, block: SvgStops.() -> Unit): String = definition("radialGradient", id) {
        SvgStops(parent).block()
    }
}

/**
 * 渐变中的颜色和透明度，位置范围为0到1
 */
@SvgDsl
class SvgStops internal constructor(private val gradient: Element) {
    @Suppress("unused")
    fun stop(offset: Double, color: String, opacity: Double = 1.0) {
        require(offset in 0.0..1.0 && opacity in 0.0..1.0)
        val stop = gradient.ownerDocument.createElementNS(SvgDocument.NS, "stop")
        stop.setAttribute("offset", offset.toString())
        stop.setAttribute("stop-color", color)
        stop.setAttribute("stop-opacity", opacity.toString())
        gradient.appendChild(stop)
    }
}
