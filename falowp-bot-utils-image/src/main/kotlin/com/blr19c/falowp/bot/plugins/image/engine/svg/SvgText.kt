package com.blr19c.falowp.bot.plugins.image.engine.svg

import com.blr19c.falowp.bot.plugins.image.engine.render.TextWatermark
import org.w3c.dom.Element
import java.awt.Font
import java.awt.geom.AffineTransform
import java.awt.geom.PathIterator

/**
 * 将应用单独加载的字体转换为轮廓，无需向系统注册字体或修改全局字体缓存
 * 未指定Font时保留原生SVG文字、字体族及复杂的tspan排版
 */
internal object SvgText {
    private fun Element.coordinate(name: String): Float {
        val value = getAttribute(name).removeSuffix("px")
        return if (value.isBlank()) 0f else value.toFloat().also { require(it.isFinite()) }
    }

    /**
     * 文字转成路径后不再参与SVG字体继承，因此先从根节点向下计算文字样式
     * 同一元素中行内样式优先于同名展示属性
     */
    private class Style(val font: Font, val anchor: String = "start") {
        fun inherit(element: Element): Style {
            val inline = element.getAttribute("style").splitToSequence(';')
                .filter { ':' in it }
                .associate { declaration ->
                    val name = declaration.substringBefore(':').trim().lowercase()
                    name to declaration.substringAfter(':').trim().removeSuffix("!important")
                }
            fun value(name: String) = (inline[name] ?: element.getAttribute(name)).trim().lowercase()
                .takeUnless { it.isEmpty() || it == "inherit" || it == "unset" }

            val length = value("font-size")
            val size = when {
                length == null -> font.size2D
                length.endsWith('%') -> length.dropLast(1).toFloat() * font.size2D / 100
                length.endsWith("em") -> length.dropLast(2).toFloat() * font.size2D
                length.endsWith("pt") -> length.dropLast(2).toFloat() * 96 / 72
                else -> length.removeSuffix("px").toFloat()
            }
            require(size in 0.01f..32767f) { "SVG字号超出范围" }
            val bold = when (val weight = value("font-weight")) {
                "bold", "bolder" -> true
                "normal", "lighter" -> false
                else -> weight?.toFloatOrNull()?.let { it >= 600 } ?: font.isBold
            }
            val italic = when (value("font-style")) {
                "italic", "oblique" -> true
                "normal" -> false
                else -> font.isItalic
            }
            val style = (if (bold) Font.BOLD else 0) or (if (italic) Font.ITALIC else 0)
            return Style(font.deriveFont(style, size), value("text-anchor") ?: anchor)
        }
    }

    fun outline(parent: Element, font: Font) {
        fun visit(node: Element, inherited: Style) {
            if (!node.hasChildNodes()) return
            val style = inherited.inherit(node)
            if (node.localName == "text") return replace(node, style)
            val children = node.childNodes
            for (index in 0 until children.length) {
                val child = children.item(index) as? Element ?: continue
                visit(child, style)
            }
        }
        visit(parent, Style(font))
    }

    fun replace(element: Element, font: Font) = replace(element, Style(font).inherit(element))

    private fun replace(element: Element, style: Style) {
        require(element.getElementsByTagName("*").length == 0) { "自定义Font仅支持纯文字元素" }
        val text = element.textContent
        if (text.isEmpty()) return
        require(text.length <= 8192) { "单个文字元素转轮廓时最多支持8192个字符" }
        val layout = TextWatermark.layout(text, style.font, emptyList())
        val offset = when (style.anchor) {
            "middle" -> layout.advance / 2
            "end" -> layout.advance
            else -> 0f
        }
        val x = element.coordinate("x") - offset
        val y = element.coordinate("y")
        val transform = AffineTransform.getTranslateInstance(x.toDouble(), y.toDouble())
        val iterator = layout.getOutline(transform).getPathIterator(null)
        val path = element.ownerDocument.createElementNS(SvgDocument.NS, "path")
        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            if (attribute.nodeName !in setOf("x", "y")) {
                path.setAttributeNS(attribute.namespaceURI, attribute.nodeName, attribute.nodeValue)
            }
        }
        path.setAttribute("d", pathData(iterator))
        element.parentNode.replaceChild(path, element)
    }

    private fun pathData(iterator: PathIterator): String = buildString {
        val coordinates = FloatArray(6)
        val lengths = intArrayOf(2, 2, 4, 6, 0)
        while (!iterator.isDone) {
            val command = iterator.currentSegment(coordinates)
            append("MLQCZ"[command])
            for (index in 0 until lengths[command]) append(' ').append(coordinates[index])
            require(length <= SvgDocument.MAX_BYTES) { "文字轮廓超过16 MiB" }
            iterator.next()
        }
    }
}
