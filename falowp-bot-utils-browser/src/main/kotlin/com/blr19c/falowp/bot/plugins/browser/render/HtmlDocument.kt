package com.blr19c.falowp.bot.plugins.browser.render

import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.Page
import com.microsoft.playwright.Route
import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
import java.net.URI
import java.net.URISyntaxException

/**
 * 每个文档使用独立的虚拟站点，只有授权的图片请求可以访问网络
 */
internal class HtmlDocument(
    private val html: String,
    private val resources: Map<String, HtmlResource>,
    private val directories: Map<String, HtmlDirectory>,
    private val hosts: ImageHosts
) {
    /**
     * 先注册路由再加载文档，使相对路径、样式表和字体遵循浏览器的解析规则
     */
    fun open(context: BrowserContext, styles: List<String>): Page {
        val content = if (styles.isEmpty()) html else applyStyles(styles)
        context.route("**/*") { respond(it, content) }
        val page = context.newPage()
        // 背景图不在 document.images 中，同样需要检查加载结果
        var imageFailed = false
        page.onRequestFailed { if (it.resourceType() == "image") imageFailed = true }
        page.onResponse { if (it.request().resourceType() == "image" && it.status() >= 400) imageFailed = true }
        page.navigate(ORIGIN)
        page.evaluate("() => document.fonts.ready.then(() => true)")
        verifyImages(page)
        check(!imageFailed) { "页面图片加载失败，请检查资源路径和允许访问的域名" }
        return page
    }

    /**
     * 请求成功不代表图片可用，截图前等待浏览器解码，避免将破图图标当作正常结果
     */
    private fun verifyImages(page: Page) {
        val failed = page.evaluate(
            """
            async () => {
                const images = Array.from(document.images);
                const results = await Promise.all(images.map(async image => {
                    try {
                        await image.decode();
                        return true;
                    } catch {
                        return false;
                    }
                }));
                return results.indexOf(false);
            }
            """.trimIndent()
        ) as Int
        check(failed < 0) { "页面第${failed + 1}张图片加载或解码失败" }
    }

    /**
     * 导航前将样式加入文档头，背景图片与字体一同参与首次页面加载
     */
    private fun applyStyles(styles: List<String>): String {
        val document = Jsoup.parse(html)
        document.outputSettings().prettyPrint(false)
        for (css in styles) {
            document.head().appendElement("style").appendChild(DataNode(css.replace("</", "<\\/")))
        }
        return document.outerHtml()
    }

    private fun respond(route: Route, content: String) {
        val request = route.request()
        val url = request.url()
        if (request.resourceType() == "document") {
            if (url != ORIGIN) return route.abort()
            return route.fulfill(
                Route.FulfillOptions()
                    .setHeaders(mapOf("Content-Security-Policy" to policy(), "Referrer-Policy" to "no-referrer"))
                    .setContentType("text/html; charset=utf-8")
                    .setBody(content)
            )
        }
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return route.abort()
        }
        if (!url.startsWith(ORIGIN)) {
            if (request.resourceType() != "image" || request.method() != "GET" || !hosts.allows(uri)) {
                return route.abort()
            }
            return route.resume()
        }
        val path = uri.path.removePrefix("/")
        val resource = resources[path] ?: resolve(path) ?: return route.abort()
        route.fulfill(Route.FulfillOptions().setContentType(resource.contentType).setBodyBytes(resource.content))
    }

    /**
     * 按最长目录前缀解析，避免子目录未命中时意外读取父目录中的同名文件
     */
    private fun resolve(path: String): HtmlResource? {
        for ([prefix, directory] in directories) {
            if (prefix.isEmpty()) return directory.resolve(path)
            if (path.startsWith("$prefix/")) return directory.resolve(path.removePrefix("$prefix/"))
        }
        return null
    }

    private fun policy(): String {
        return "default-src 'none'; style-src 'self' 'unsafe-inline'; img-src 'self' data: ${hosts.sources}; " +
                "font-src 'self' data:; base-uri 'none'; form-action 'none'; sandbox allow-same-origin"
    }

    private companion object {
        const val ORIGIN = "https://falowp.invalid/"
    }
}
