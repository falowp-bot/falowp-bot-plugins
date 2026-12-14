package com.blr19c.falowp.bot.plugins.browser

import com.blr19c.falowp.bot.plugins.browser.render.HtmlDocument
import com.blr19c.falowp.bot.plugins.browser.render.ImageHosts
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.options.ScreenshotAnimations
import com.microsoft.playwright.options.ServiceWorkerPolicy
import kotlin.math.ceil

/**
 * 静态 HTML 渲染器
 * 复用配置快照，每次渲染使用独立页面
 */
class HtmlRenderer @PublishedApi internal constructor(config: HtmlRenderConfig) {
    private val width = config.width
    private val height = config.height
    private val scale = config.scale
    private val transparent = config.transparent
    private val resources = config.resources.toMap()
    private val directories = config.directories.toSortedMap(compareByDescending<String> { it.length }.thenBy { it })
    private val hosts = ImageHosts(config.hosts.toSet())
    private val styles = config.styles.toList()

    init {
        require(scale in 0.5..4.0) { "截图倍率必须在0.5到4之间" }
        checkSize(width.toDouble(), height.toDouble())
    }

    /**
     * 按页面实际排版尺寸截取首个匹配 [selector] 的元素，返回 PNG 字节
     * [html] 中的脚本不会执行，外部图片仅允许使用 [HtmlRenderConfig.allowImages] 指定的域名
     * 页面图片请求失败或 img 元素无法解码时抛出异常
     */
    suspend fun render(html: String, selector: String = "body"): ByteArray {
        require(html.isNotBlank()) { "HTML内容不能为空" }
        require(selector.isNotBlank()) { "页面元素选择器不能为空" }
        val options = Browser.NewContextOptions()
            .setViewportSize(width, height)
            .setDeviceScaleFactor(scale)
            .setJavaScriptEnabled(false)
            .setOffline(hosts.offline)
            .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
            .setAcceptDownloads(false)
        return BrowserUtils.withSession(options) {
            val page = HtmlDocument(html, resources, directories, hosts).open(this, styles)
            val element = page.locator(selector).first()
            require(element.count() > 0) { "未找到匹配的页面元素:$selector" }
            val bounds = requireNotNull(element.boundingBox()) { "页面元素不可见:$selector" }
            checkSize(bounds.width, bounds.height)
            element.screenshot(
                Locator.ScreenshotOptions()
                    .setAnimations(ScreenshotAnimations.DISABLED)
                    .setOmitBackground(transparent)
            )
        }
    }

    /**
     * 分别限制视口与实际截图的像素数量
     */
    private fun checkSize(width: Double, height: Double) {
        val pixelsX = ceil(width * scale)
        val pixelsY = ceil(height * scale)
        require(pixelsX in 1.0..32768.0 && pixelsY in 1.0..32768.0 && pixelsX * pixelsY <= 64_000_000) {
            "截图宽高必须在1到32768像素之间且总像素数不能超过6400万"
        }
    }
}
