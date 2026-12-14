package com.blr19c.falowp.bot.plugins.image.engine.svg

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.engine.render.ImageFonts
import com.blr19c.falowp.bot.plugins.image.spi.ImageSource
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.awt.Font
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.roundToInt

/**
 * 仅将校验并重新序列化后的SVG交给原生缓冲区加载器，不提供外部资源基址
 */
internal object SvgDocument {
    const val NS = "http://www.w3.org/2000/svg"
    const val XLINK = "http://www.w3.org/1999/xlink"
    internal const val MAX_BYTES = 16 * 1024 * 1024
    private val localUrl = Regex("""url\s*\(\s*['"]?#[\w.:-]+['"]?\s*\)""", RegexOption.IGNORE_CASE)
    private val url = Regex("""url\s*\(""", RegexOption.IGNORE_CASE)
    private val length = Regex("""([+]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)(px|pt|pc|in|mm|cm|%)?""")

    private fun builder() = DocumentBuilderFactory.newDefaultNSInstance().apply {
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setAttribute("jdk.xml.dtd.support", "deny")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        setAttribute("jdk.xml.maxElementDepth", "96")
        isXIncludeAware = false
        isExpandEntityReferences = false
        isCoalescing = true
    }.newDocumentBuilder().apply {
        setErrorHandler(object : DefaultHandler() {
            override fun error(e: SAXParseException) = throw e
            override fun fatalError(e: SAXParseException) = throw e
        })
    }

    fun create(width: Int, height: Int): Element {
        checkImageSize(width, height)
        val document = builder().newDocument()
        return document.createElementNS(NS, "svg").apply {
            document.appendChild(this)
            setAttribute("width", width.toString())
            setAttribute("height", height.toString())
        }
    }

    /**
     * 常见XML输入在创建编辑任务时即校验，原生加载前再按实际解码器检查
     */
    fun isXml(bytes: ByteArray): Boolean {
        if (bytes.size < 2) return false
        val prefix = ((bytes[0].toInt() and 255) shl 8) or (bytes[1].toInt() and 255)
        if (prefix == 0xfffe || prefix == 0xfeff || prefix == 0x003c) return true
        var index = if (prefix == 0xefbb && bytes.getOrNull(2) == 0xbf.toByte()) 3 else 0
        while (index < bytes.size && bytes[index].toInt().toChar() in " \t\n\r") index++
        return index < bytes.size && bytes[index].toInt() == '<'.code
    }

    fun checked(bytes: ByteArray): ImageSource.Svg = render(parse(bytes), null, null, 1.0, null)

    fun parse(bytes: ByteArray): Element {
        require(bytes.size in 1..MAX_BYTES) { "SVG内容为空或超过16 MiB" }
        val document = try {
            builder().parse(bytes.inputStream())
        } catch (error: SAXException) {
            throw IllegalArgumentException("SVG文档无效", error)
        }
        require(document.documentElement.localName == "svg") { "需要SVG根元素" }
        if (document.documentElement.namespaceURI == null) document.documentElement.setAttribute("xmlns", NS)
        return document.documentElement
    }

    private fun pixels(value: String): Double? {
        if (value.isBlank()) return null
        val match = requireNotNull(length.matchEntire(value.trim())) { "无法识别SVG长度" }
        val factor = when (match.groupValues[2]) {
            "%" -> return null
            "pt" -> 96.0 / 72
            "pc" -> 16.0
            "in" -> 96.0
            "mm" -> 96.0 / 25.4
            "cm" -> 96.0 / 2.54
            else -> 1.0
        }
        return (match.groupValues[1].toDouble() * factor).also { require(it.isFinite() && it > 0) }
    }

    private fun size(root: Element, width: Int?, height: Int?, scale: Double) {
        require(scale.isFinite() && scale > 0 && (width == null || width > 0) && (height == null || height > 0))
        val view = root.getAttribute("viewBox").takeIf { it.isNotBlank() }?.trim()?.split(Regex("[,\\s]+"))
            ?.map(String::toDouble)
        require(view == null || view.size == 4 && view.all { it.isFinite() } && view[2] > 0 && view[3] > 0)
        val w = pixels(root.getAttribute("width"))
        val h = pixels(root.getAttribute("height"))
        val ratio = if (view != null) view[2] / view[3] else null
        val naturalWidth = w ?: if (h != null && ratio != null) h * ratio else view?.get(2) ?: width?.toDouble()
        val naturalHeight = h ?: if (w != null && ratio != null) w / ratio else view?.get(3) ?: height?.toDouble()
        require(naturalWidth != null && naturalHeight != null) { "SVG需要宽高或viewBox" }
        val fit = when {
            width != null && height != null -> minOf(width / naturalWidth, height / naturalHeight)
            width != null -> width / naturalWidth
            height != null -> height / naturalHeight
            else -> 1.0
        }
        val targetWidth = (naturalWidth * fit * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (naturalHeight * fit * scale).roundToInt().coerceAtLeast(1)
        checkImageSize(targetWidth, targetHeight)
        if (view == null) root.setAttribute("viewBox", "0 0 $naturalWidth $naturalHeight")
        root.setAttribute("width", targetWidth.toString())
        root.setAttribute("height", targetHeight.toString())
    }

    /**
     * 只允许文档内引用及经格式和尺寸检查的内嵌位图
     */
    private fun reference(element: Element, attribute: Node): Long {
        val value = attribute.nodeValue
        if (value.startsWith("#")) return 0
        val type = when (value.substringBefore(',')) {
            "data:image/png;base64" -> "png"
            "data:image/jpeg;base64" -> "jpeg"
            "data:image/webp;base64" -> "webp"
            else -> throw IllegalArgumentException("SVG禁止引用外部资源或不支持的内嵌格式")
        }
        require(element.localName == "image") { "仅image元素支持内嵌图片" }
        val bytes = Base64.getDecoder().decode(value.substringAfter(',').filterNot(Char::isWhitespace))
        MemoryCacheImageInputStream(bytes.inputStream()).use { stream ->
            val reader = requireNotNull(ImageIO.getImageReaders(stream).asSequence().firstOrNull()) { "无效的内嵌图片" }
            try {
                require(reader.formatName.equals(type, ignoreCase = true)) { "内嵌图片格式与声明不符" }
                reader.setInput(stream, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                checkImageSize(width, height)
                if (type == "webp") {
                    val png = ImageUtils.edit(bytes).encodePng(3)
                    require(png.size <= MAX_BYTES / 4 * 3) { "转换后的内嵌图片超过限制" }
                    attribute.nodeValue = "data:image/png;base64," + Base64.getEncoder().encodeToString(png)
                }
                return width.toLong() * height
            } finally {
                reader.dispose()
            }
        }
    }

    private fun checkStyle(value: String) {
        require('\\' !in value && "/*" !in value && '@' !in value &&
                !url.containsMatchIn(localUrl.replace(value, ""))) { "SVG样式仅可引用文档内资源" }
    }

    private fun validate(node: Node, depth: Int = 0): Long {
        var pixels = 0L
        require(depth <= 96 && node.nodeType != Node.PROCESSING_INSTRUCTION_NODE) { "不支持的SVG文档结构" }
        if (node is Element) {
            require(node.namespaceURI == null || node.namespaceURI == NS) { "不支持的SVG命名空间" }
            require(node.localName !in setOf("script", "foreignObject", "include")) { "不支持的SVG元素" }
            if (node.localName == "style") checkStyle(node.textContent)
            val attributes = node.attributes
            for (index in 0 until attributes.length) {
                val attribute = attributes.item(index)
                val key = attribute.localName ?: attribute.nodeName
                val value = attribute.nodeValue
                require(key != "base" && key != "src" && !key.startsWith("on", ignoreCase = true)) { "不支持的SVG属性" }
                if (key == "href") pixels += reference(node, attribute)
                else if (key == "style" || '(' in value || '\\' in value) checkStyle(value)
            }
            //兼容仅识别xlink:href的原生渲染器
            if (node.hasAttribute("href")) {
                node.setAttributeNS(XLINK, "xlink:href", node.getAttribute("href"))
                node.removeAttribute("href")
            }
        }
        var child = node.firstChild
        while (child != null) {
            pixels += validate(child, depth + 1)
            require(pixels <= 64_000_000) { "内嵌图片总像素不能超过6400万" }
            child = child.nextSibling
        }
        return pixels
    }

    fun render(root: Element, width: Int?, height: Int?, scale: Double, font: Font?): ImageSource.Svg {
        val document = root.ownerDocument
        size(root, width, height, scale)
        validate(document)
        if (!root.hasAttribute("font-family") && ImageFonts.preferred.isNotEmpty()) {
            root.setAttribute("font-family", ImageFonts.preferred.joinToString(", ") + ", sans-serif")
        }
        if (font != null) SvgText.outline(root, font)
        val bytes = serialize(document)
        require(bytes.size <= MAX_BYTES) { "SVG内容超过16 MiB" }
        return ImageSource.Svg(bytes)
    }

    private fun serialize(document: Document): ByteArray {
        val transformer = TransformerFactory.newDefaultInstance().apply {
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "")
        }.newTransformer()
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
        val bytes = ByteArrayOutputStream()
        transformer.transform(DOMSource(document), StreamResult(bytes))
        return bytes.toByteArray()
    }
}
