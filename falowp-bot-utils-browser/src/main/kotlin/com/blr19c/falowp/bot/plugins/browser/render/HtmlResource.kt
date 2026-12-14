package com.blr19c.falowp.bot.plugins.browser.render

import java.io.InputStream

/**
 * 静态页面资源，仅支持图片、样式及字体
 */
internal class HtmlResource(val contentType: String, val content: ByteArray) {
    companion object {
        const val MAX_BYTES = 16 * 1024 * 1024

        fun checkPath(path: String) {
            require(path.none { it in "\\:?#%" || it.isISOControl() } &&
                    path.split('/').none { it.isBlank() || it == "." || it == ".." }) {
                "HTML资源必须使用相对路径:$path"
            }
        }

        fun contentType(path: String): String? = when (val extension = path.substringAfterLast('.', "").lowercase()) {
            "css" -> "text/css; charset=utf-8"
            "svg" -> "image/svg+xml"
            "jpg", "jpeg" -> "image/jpeg"
            "png", "webp", "gif", "avif", "bmp" -> "image/$extension"
            "ttf", "otf", "woff", "woff2" -> "font/$extension"
            else -> null
        }

        fun local(path: String, bytes: ByteArray): HtmlResource {
            checkPath(path)
            val type = requireNotNull(contentType(path)) { "不支持的HTML资源类型:$path" }
            require(bytes.size in 1..MAX_BYTES) { "HTML资源不能为空或超过16 MiB:$path" }
            return HtmlResource(type, bytes)
        }

        fun read(path: String, input: InputStream): HtmlResource {
            return input.use { local(path, it.readNBytes(MAX_BYTES + 1)) }
        }
    }
}
