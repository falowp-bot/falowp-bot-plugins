package com.blr19c.falowp.bot.plugins.browser

import com.blr19c.falowp.bot.plugins.browser.render.HtmlResource
import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.CRC32
import javax.xml.parsers.SAXParserFactory

/**
 * 可跨模板复用的标识，通过 [BrowserUtils.loadLogo] 加载
 * 使用 [HtmlRenderConfig.logo] 注册相对路径，或在图片地址中直接引用 [dataUri]
 */
class BrowserLogo private constructor(internal val resource: HtmlResource) {
    /**
     * 内置 falowp-bot 标识的原图格式
     */
    enum class Format(private val extension: String) {
        SVG("svg"), PNG("png"), JPEG("jpg"), WEBP("webp");

        internal val logo by lazy {
            val path = "plugins/browser/logo/falowp-bot.$extension"
            val stream = checkNotNull(BrowserLogo::class.java.getResourceAsStream("/$path")) { "缺少内置标识:$path" }
            BrowserLogo(HtmlResource.read(path, stream))
        }
    }

    /**
     * 用于 img 的 src 或 CSS 的 url()，首次访问时编码
     */
    val dataUri: String by lazy {
        "data:${resource.contentType};base64,${Base64.getEncoder().encodeToString(resource.content)}"
    }

    /**
     * 等比居中绘制到指定尺寸的透明画布，返回 PNG 字节
     */
    @Suppress("unused")
    suspend fun render(width: Int, height: Int = width): ByteArray {
        val html = """
            <body style="margin:0">
                <img src="logo" style="display:block;width:100vw;height:100vh;object-fit:contain">
            </body>
        """.trimIndent()
        return BrowserUtils.render(html, "img") {
            this.width = width
            this.height = height
            transparent = true
            logo("logo", this@BrowserLogo)
        }
    }

    companion object {
        /**
         * 内置 falowp-bot 矢量标识
         */
        val falowpBot: BrowserLogo get() = Format.SVG.logo

        internal fun forPath(path: String): BrowserLogo {
            val file = path.substringAfterLast('/')
            return when (file.substringAfterLast('.', "svg").lowercase()) {
                "svg" -> falowpBot
                "png" -> Format.PNG.logo
                "jpg", "jpeg" -> Format.JPEG.logo
                "webp" -> Format.WEBP.logo
                else -> throw IllegalArgumentException("不支持的内置标识格式:$path")
            }
        }

        internal fun load(stream: InputStream): BrowserLogo = stream.use {
            load(it.readNBytes(HtmlResource.MAX_BYTES + 1), copy = false)
        }

        internal fun load(bytes: ByteArray, copy: Boolean = true): BrowserLogo {
            require(bytes.size in 1..HtmlResource.MAX_BYTES) { "标识内容为空或超过16 MiB" }
            val content = if (copy) bytes.copyOf() else bytes
            return BrowserLogo(HtmlResource(imageType(content), content))
        }

        private fun imageType(bytes: ByteArray): String {
            val header = String(bytes, 0, minOf(bytes.size, 12), Charsets.ISO_8859_1)
            return when {
                header.startsWith("\u0089PNG\r\n\u001a\n") -> {
                    checkPng(bytes)
                    "image/png"
                }
                header.startsWith("\u00ff\u00d8\u00ff") -> "image/jpeg"
                header.startsWith("RIFF") && header.startsWith("WEBP", 8) -> "image/webp"
                header.startsWith("GIF87a") || header.startsWith("GIF89a") -> "image/gif"
                header.startsWith("BM") -> "image/bmp"
                header.startsWith("ftypavif", 4) || header.startsWith("ftypavis", 4) -> "image/avif"
                else -> {
                    checkSvg(bytes)
                    "image/svg+xml"
                }
            }
        }

        /**
         * 按块校验 PNG 长度和校验码，不在 JVM 中展开像素
         */
        private fun checkPng(bytes: ByteArray) {
            val input = ByteBuffer.wrap(bytes, 8, bytes.size - 8)
            val checksum = CRC32()
            var hasData = false
            while (input.remaining() >= 12) {
                val length = input.int
                require(length in 0..input.remaining() - 8) { "PNG 数据块长度无效" }
                val offset = input.position()
                val type = String(bytes, offset, 4, Charsets.ISO_8859_1)
                if (offset == 12) require(type == "IHDR" && length == 13) { "PNG 文件头无效" }
                checksum.reset()
                checksum.update(bytes, offset, length + 4)
                input.position(offset + 4 + length)
                require(input.int == checksum.value.toInt()) { "PNG 数据块校验失败" }
                if (type == "IDAT" && length > 0) hasData = true
                if (type == "IEND") {
                    require(hasData && length == 0) { "PNG 图片数据无效" }
                    return
                }
            }
            throw IllegalArgumentException("PNG 标识内容不完整")
        }

        /**
         * 校验 SVG 文档，不解析外部实体，渲染时始终按图片资源加载
         */
        private fun checkSvg(bytes: ByteArray) {
            val factory = SAXParserFactory.newDefaultNSInstance().apply {
                //SAX 特性标识不会触发网络访问
                @Suppress("HttpUrlsUsage")
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            try {
                factory.newSAXParser().parse(bytes.inputStream(), object : DefaultHandler() {
                    private var root = true

                    override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                        if (!root) return
                        require(localName == "svg" && uri == "http://www.w3.org/2000/svg") {
                            "请提供有效的 SVG 或位图标识"
                        }
                        root = false
                    }
                })
            } catch (e: SAXException) {
                throw IllegalArgumentException("标识格式不支持或 SVG 内容无效", e)
            }
        }
    }
}
