package com.blr19c.falowp.bot.plugins.browser

import com.blr19c.falowp.bot.plugins.browser.help.BrowserHelp
import com.blr19c.falowp.bot.plugins.browser.render.HtmlResource
import com.blr19c.falowp.bot.plugins.browser.runtime.BrowserPool
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.plugin.help.CommonHelpRenderer
import com.blr19c.falowp.bot.system.plugin.help.HelpPage
import com.blr19c.falowp.bot.system.readResource
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.Page
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * 浏览器工具
 * 使用 [render] 生成静态图片，使用 [withPage] 或 [withSession] 执行浏览器操作
 */
@PluginUtils
@Suppress("unused")
object BrowserUtils : PluginLifecycle, CommonHelpRenderer {
    @Volatile
    private var pool: BrowserPool? = runBlocking { BrowserPool.create(BrowserConfig()) }

    /**
     * 使用插件描述中的 HTML 和样式绘制帮助
     */
    override suspend fun renderHelp(page: HelpPage): ByteArray = BrowserHelp.render(page)

    /**
     * 获取可在模板间复用的 falowp-bot 标识，默认使用矢量原图
     */
    fun logo(format: BrowserLogo.Format = BrowserLogo.Format.SVG): BrowserLogo = format.logo

    /**
     * 返回 falowp-bot 原始 SVG
     */
    fun logoSvg(): String = BrowserLogo.falowpBot.resource.content.decodeToString()

    /**
     * 返回内置标识的独立副本，位图为 512 像素，JPEG 使用白色背景
     */
    fun logoBytes(format: BrowserLogo.Format = BrowserLogo.Format.PNG): ByteArray = format.logo.resource.content.copyOf()

    /**
     * 从插件资源目录加载标识，例如 logos/partner.svg
     */
    fun loadLogo(
        resource: String,
        loader: ClassLoader = Thread.currentThread().contextClassLoader ?: BrowserUtils::class.java.classLoader
    ): BrowserLogo {
        val path = resource.removePrefix("/")
        HtmlResource.checkPath(path)
        val stream = requireNotNull(loader.getResourceAsStream(path)) { "找不到标识资源:$resource" }
        return BrowserLogo.load(stream)
    }

    /**
     * 从本地文件加载标识
     */
    fun loadLogo(path: Path): BrowserLogo = BrowserLogo.load(Files.newInputStream(path))

    /**
     * 从本地文件加载标识
     */
    fun loadLogo(file: File): BrowserLogo = loadLogo(file.toPath())

    /**
     * 从图片字节加载标识，支持 SVG、PNG、JPEG、WebP、GIF、BMP 和 AVIF
     */
    fun loadLogo(bytes: ByteArray): BrowserLogo = BrowserLogo.load(bytes)

    /**
     * 将 HTML 中首个匹配 [selector] 的元素渲染为 PNG
     * 截取正文或指定元素，支持内联样式、数据 URI 和显式提供的资源，默认禁止脚本及外部访问
     *
     * @param configure 配置视口、输出倍率、背景、样式及资源
     * @return 可直接发送或交给图片工具编辑的 PNG 字节
     */
    suspend inline fun render(
        html: String,
        selector: String = "body",
        configure: HtmlRenderConfig.() -> Unit = {}
    ): ByteArray = renderer(configure).render(html, selector)

    /**
     * 读取类路径中的 HTML 模板，按模板所在目录解析相对资源
     * 例如 static/help.html 引用 images/logo.svg 时读取 static/images/logo.svg
     */
    suspend inline fun renderResource(
        path: String,
        selector: String = "body",
        configure: HtmlRenderConfig.() -> Unit = {}
    ): ByteArray {
        val template = path.removePrefix("/")
        val html = readResource(template).decodeToString()
        val root = template.substringBeforeLast('/', "")
        return render(html, selector) {
            if (root.isNotEmpty()) classpathDirectory(root)
            configure()
        }
    }

    /**
     * 创建可并发复用的渲染器，同一套样式和资源只需配置一次
     * 创建渲染器时不额外申请浏览器会话
     */
    inline fun renderer(configure: HtmlRenderConfig.() -> Unit): HtmlRenderer {
        return HtmlRenderer(HtmlRenderConfig().apply(configure))
    }

    /**
     * 在独立页面中执行可信操作，允许网络访问及脚本执行
     * 回调应返回处理结果，页面在回调结束后自动关闭
     */
    suspend fun <T> withPage(
        options: Browser.NewContextOptions = Browser.NewContextOptions(),
        block: Page.() -> T
    ): T = withSession(options) {
        newPage().block()
    }

    /**
     * 在独立会话中执行可信操作，多个页面可共享登录状态
     * 会话及页面仅限在回调所在的线程内使用，回调结束后自动关闭
     */
    suspend fun <T> withSession(
        options: Browser.NewContextOptions = Browser.NewContextOptions(),
        block: BrowserContext.() -> T
    ): T = PluginRuntime.execute(BrowserUtils::class) {
        checkNotNull(pool) { "浏览器已停用" }.execute(options, block)
    }

    /**
     * 提前启动一个浏览器，减少首次渲染的等待时间
     */
    suspend fun warmUp() {
        withPage { }
    }

    /**
     * 重新启用时按最新配置初始化
     */
    override suspend fun onEnable() {
        pool = BrowserPool.create(BrowserConfig())
    }

    /**
     * 停用时释放浏览器，再次启用后按需读取配置
     */
    override suspend fun onDisable() {
        val previous = pool
        pool = null
        previous?.close()
    }
}
