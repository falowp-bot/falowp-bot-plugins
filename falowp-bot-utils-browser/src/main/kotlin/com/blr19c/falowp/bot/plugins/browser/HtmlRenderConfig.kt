package com.blr19c.falowp.bot.plugins.browser

import com.blr19c.falowp.bot.plugins.browser.render.HtmlDirectory
import com.blr19c.falowp.bot.plugins.browser.render.HtmlResource
import com.blr19c.falowp.bot.plugins.browser.render.ImageHosts
import java.nio.file.Files
import java.nio.file.Path

/**
 * HTML 渲染配置
 * 视口宽高用于页面排版，输出范围由目标元素决定
 * 视口和截图在应用倍率后单边最多 32768 像素，总像素数不超过 6400 万
 *
 * @property width 视口宽度，单位为 CSS 像素
 * @property height 视口高度，单位为 CSS 像素，不限制长图内容高度
 * @property scale 输出倍率，范围 0.5 到 4.0
 * @property transparent 隐藏浏览器默认白色背景，保留页面自身的背景样式
 */
@Suppress("unused")
class HtmlRenderConfig @PublishedApi internal constructor() {
    var width: Int = 1280
    var height: Int = 720
    var scale: Double = 1.0
    var transparent: Boolean = false

    internal val resources = mutableMapOf<String, HtmlResource>()
    internal val hosts = mutableSetOf<String>()
    internal val directories = mutableMapOf<String, HtmlDirectory>()
    internal val styles = mutableListOf<String>()

    /**
     * 在文档已有样式后追加 CSS，按调用顺序生效
     */
    fun style(css: String) {
        styles.add(css)
    }

    /**
     * 注册模板内的标识，默认对应 <img src="falowp-bot.svg">
     * 内置标识按 [path] 的扩展名选择原图，自定义 [logo] 使用加载时识别的图片类型
     */
    fun logo(path: String = "falowp-bot.svg", logo: BrowserLogo = BrowserLogo.forPath(path)) {
        HtmlResource.checkPath(path)
        register(path, logo.resource)
    }

    /**
     * 注册图片、样式表或字体，HTML 和 CSS 均可按相对路径引用
     * 例如 `resource("images/logo.svg", bytes)` 对应 `<img src="images/logo.svg">`
     *
     * @param path 模板内的相对路径，文件扩展名决定资源类型
     * @param bytes 资源内容，注册时复制，后续修改原数组不会影响渲染
     */
    fun resource(path: String, bytes: ByteArray) {
        register(path, HtmlResource.local(path, bytes.copyOf()))
    }

    /**
     * 读取指定文件，按模板中的相对路径注册资源
     */
    fun resource(path: String, file: Path) {
        register(path, HtmlResource.read(path, Files.newInputStream(file)))
    }

    /**
     * 从插件或应用的类路径读取资源，默认使用与模板相同的路径
     */
    fun classpath(path: String, source: String = path) {
        val stream = Thread.currentThread().contextClassLoader.getResourceAsStream(source.removePrefix("/"))
        register(path, HtmlResource.read(path, requireNotNull(stream) { "未找到类路径资源:$source" }))
    }

    /**
     * 按需读取指定目录下的图片、样式及字体，子目录保持原有结构
     * [prefix] 为模板中的目录名，留空时挂载到页面根目录。显式注册的资源优先
     */
    fun directory(root: Path, prefix: String = "") {
        mount(prefix, HtmlDirectory.Local(root))
    }

    /**
     * 挂载 resources 下的指定目录，支持开发目录与打包后的 JAR
     * 例如 classpathDirectory("static") 使模板可以直接引用 images/logo.svg
     */
    fun classpathDirectory(root: String, prefix: String = "") {
        mount(prefix, HtmlDirectory.Classpath(root.trim('/')))
    }

    private fun mount(prefix: String, directory: HtmlDirectory) {
        if (prefix.isNotEmpty()) HtmlResource.checkPath(prefix)
        require(prefix !in directories) { "资源目录重复注册:$prefix" }
        directories[prefix] = directory
    }

    /**
     * 仅允许从指定域名加载 HTTPS 图片，例如 allowImages("*.hdslb.com")
     * 通配符只匹配子域名，域名应由插件指定，不能直接使用消息中的输入
     */
    fun allowImages(vararg domains: String) {
        domains.mapTo(hosts, ImageHosts::normalize)
    }

    private fun register(path: String, resource: HtmlResource) {
        require(path !in resources) { "HTML资源重复注册:$path" }
        resources[path] = resource
    }
}
