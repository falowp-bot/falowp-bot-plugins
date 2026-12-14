package com.blr19c.falowp.bot.plugins.browser.render

import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

/**
 * 将模板中的虚拟目录映射到指定的文件目录或类路径
 */
internal sealed class HtmlDirectory {
    fun resolve(path: String): HtmlResource? {
        if (HtmlResource.contentType(path) == null) return null
        return try {
            HtmlResource.checkPath(path)
            load(path)
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    protected abstract fun load(path: String): HtmlResource?

    /**
     * 文件系统目录只允许读取真实路径仍在根目录内的常规文件
     */
    class Local(root: Path) : HtmlDirectory() {
        private val directory = root.toRealPath()

        init {
            require(Files.isDirectory(directory)) { "资源目录无效:$root" }
        }

        override fun load(path: String): HtmlResource? {
            val file = directory.resolve(path).toRealPath()
            if (!file.startsWith(directory) || !Files.isRegularFile(file)) return null
            return HtmlResource.read(path, Files.newInputStream(file))
        }
    }

    /**
     * 保留调用插件的类加载器，按文件名读取 JAR，无需扫描目录或解压到磁盘
     */
    class Classpath(private val root: String) : HtmlDirectory() {
        private val loader = Thread.currentThread().contextClassLoader

        init {
            HtmlResource.checkPath(root)
        }

        override fun load(path: String): HtmlResource? {
            val url = loader.getResource("$root/$path") ?: return null
            return when (url.protocol) {
                "file" -> {
                    val file = Path.of(URI.create(url.toExternalForm()))
                    var directory = file
                    repeat(path.split('/').size) { directory = directory.parent }
                    Local(directory).resolve(path)
                }
                "jar" -> HtmlResource.read(path, url.openStream())
                else -> null
            }
        }
    }
}
