package com.blr19c.falowp.bot.plugins.image

import com.blr19c.falowp.bot.plugins.image.core.ImageEngines
import com.blr19c.falowp.bot.plugins.image.engine.codec.QrCodeCodec
import com.blr19c.falowp.bot.plugins.image.engine.render.FalowpBotLogo
import com.blr19c.falowp.bot.plugins.image.engine.render.ImageFonts
import com.blr19c.falowp.bot.plugins.image.engine.render.TextWatermark
import com.blr19c.falowp.bot.plugins.image.engine.svg.SvgDocument
import com.blr19c.falowp.bot.plugins.image.spi.ImageSource
import com.blr19c.falowp.bot.plugins.image.spi.checkImageSize
import com.blr19c.falowp.bot.system.resource.MediaResource
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * 图像处理
 */
@Suppress("unused")
object ImageUtils {

    /**
     * 图片信息，宽高为应用 EXIF 方向后的像素尺寸
     */
    data class Info(val width: Int, val height: Int, val hasAlpha: Boolean)

    enum class Format { JPEG, PNG, WEBP, GIF, TIFF, AVIF }

    /**
     * 提前加载 libvips，供图片编辑、预览和编码使用
     * 缓存可用时直接加载，否则先下载运行库
     *
     * @return 无返回值，方法结束时引擎已就绪
     */
    @JvmStatic
    fun warmUp() {
        ImageEngines.core.warmUp()
    }

    /**
     * 等比缩放图片，按指定格式输出
     *
     * @param bytes 原图文件的字节内容
     * @param size 缩放后最长边的长度，单位为像素，必须大于 0
     * @param format 输出格式，默认 JPEG
     * @param quality JPEG、WebP 和 AVIF 的画质，范围 1 到 100，默认 90
     * @return 缩放并编码后的图片字节，可直接写入文件
     */
    @JvmStatic
    @JvmOverloads
    fun thumbnail(
        bytes: ByteArray,
        size: Int,
        format: Format = Format.JPEG,
        quality: Int = 90
    ): ByteArray = edit(bytes).thumbnail(size, format, quality)

    /**
     * 用文字创建透明背景的编辑任务，画布按实际字形计算尺寸，支持换行
     *
     * @param text 要绘制的文字，至少包含一个非空白字符
     * @param font 绘制用的字体、字号和字重，默认 24 号无衬线常规体，也可传入自带字体
     * @param color 文字颜色，支持透明度，默认黑色
     * @return 编辑任务，直接调用 [ImageEdit.encode] 可得到透明 PNG
     */
    @JvmStatic
    @JvmOverloads
    fun edit(
        text: String,
        font: Font = font(),
        color: Color = Color.BLACK
    ): ImageEdit {
        return ImageEdit.fromText(text, font, color)
    }

    /**
     * 读取媒体内容并创建编辑任务
     */
    @JvmStatic
    suspend fun edit(resource: MediaResource): ImageEdit = edit(resource.toBytes())

    /**
     * 创建编辑任务，可连续缩放、裁剪、调色或叠加水印
     *
     * @param bytes 原图文件的字节内容，编码完成前请保持内容不变
     * @return 编辑任务，调用 [ImageEdit.encode] 得到结果
     */
    @JvmStatic
    fun edit(bytes: ByteArray): ImageEdit {
        require(bytes.isNotEmpty()) { "图片内容为空" }
        return if (SvgDocument.isXml(bytes)) svg(bytes) else ImageEdit(ImageSource.Encoded(bytes))
    }

    /**
     * 直接读取内存图片的RGB或RGBA像素，不经过中间文件或编码
     *
     * @param image 编码完成前请保持图片内容不变
     */
    @JvmStatic
    fun edit(image: BufferedImage): ImageEdit {
        return ImageEdit(ImageSource.Raster(image))
    }

    /**
     * 生成正方形二维码，返回可继续编辑的图片
     *
     * @param content 二维码内容，保留原始空白，非ASCII文本使用UTF-8
     * @param size 包含边距的总边长，单位为像素
     * @param foreground 前景颜色，建议与背景保持高对比度
     * @param background 背景颜色，传入null使用透明背景
     * @param margin 四周最少保留的空白模块数，默认4个模块
     * @param logo 中心标识，可使用[ImageLogo.falowpBot]或[loadLogo]加载的标识
     * @param errorCorrection 纠错等级，普通二维码默认M，带标识时默认H
     */
    @JvmStatic
    @JvmOverloads
    fun qrCode(
        content: String,
        size: Int = 512,
        foreground: Color = Color.BLACK,
        background: Color? = Color.WHITE,
        margin: Int = 4,
        logo: ImageLogo? = null,
        errorCorrection: QrErrorCorrection = if (logo == null) QrErrorCorrection.M else QrErrorCorrection.H
    ): ImageEdit = canvas(size, size, opaque = background?.alpha == 255) {
        qrCode(content, 0, 0, size, foreground, background, margin, logo, errorCorrection)
    }

    /**
     * 读取图片中一个二维码的文本，未识别到时返回null
     */
    @JvmStatic
    fun readQrCode(bytes: ByteArray): String? = edit(bytes).readQrCode()

    /**
     * 直接识别内存图片中的二维码，不进行中间编码
     */
    @JvmStatic
    fun readQrCode(image: BufferedImage): String? = QrCodeCodec.read(image)

    /**
     * 从 falowp-bot 矢量标识生成指定尺寸的正方形透明图片，保留原图比例
     */
    @JvmStatic
    @JvmOverloads
    fun logo(size: Int = 512): ImageEdit {
        checkImageSize(size, size)
        val root = SvgDocument.parse(FalowpBotLogo.svg.toByteArray())
        root.setAttribute("width", size.toString())
        root.setAttribute("height", size.toString())
        return ImageEdit(SvgDocument.render(root, null, null, 1.0, null))
    }

    /**
     * 返回 falowp-bot 原始 SVG，可直接用于网页或模板
     */
    @JvmStatic
    fun logoSvg(): String = FalowpBotLogo.svg

    /**
     * 读取512像素的 falowp-bot 标识，PNG、WebP和白底JPEG直接取自内置资源
     */
    @JvmStatic
    @JvmOverloads
    fun logoBytes(format: Format = Format.PNG): ByteArray = FalowpBotLogo.bytes(format)

    /**
     * 从插件资源目录加载标识，例如logos/honkai3.svg
     * 支持SVG、PNG、JPEG、WebP、GIF、TIFF和AVIF，建议在插件初始化时加载一次
     */
    @JvmStatic
    @JvmOverloads
    fun loadLogo(
        resource: String,
        loader: ClassLoader = Thread.currentThread().contextClassLoader ?: ImageUtils::class.java.classLoader
    ): ImageLogo {
        val name = resource.removePrefix("/")
        require(name.isNotBlank() && ':' !in name && ".." !in name.split('/')) { "请指定插件资源路径" }
        return ImageLogo.load(requireNotNull(loader.getResourceAsStream(name)) { "找不到标识资源：$resource" })
    }

    /**
     * 从本地文件加载标识
     */
    @JvmStatic
    fun loadLogo(path: Path): ImageLogo = ImageLogo.load(Files.newInputStream(path))

    /**
     * 从本地文件加载标识
     */
    @JvmStatic
    fun loadLogo(file: File): ImageLogo = loadLogo(file.toPath())

    /**
     * 从图片字节加载标识，SVG与[svg]使用相同的资源限制
     */
    @JvmStatic
    fun loadLogo(bytes: ByteArray): ImageLogo = ImageLogo.load(bytes)

    /**
     * 渲染SVG模板，保留透明背景，默认按系统字体和SVG自身的字体族排版
     *
     * @param svg SVG文本，支持文档内引用和内嵌PNG、JPEG、WebP，不允许外部资源
     * @param width 目标宽度，同时指定宽高时等比适应给定范围
     * @param height 目标高度，省略宽高时使用原始尺寸或viewBox
     * @param scale 在目标尺寸基础上应用的倍率
     * @param font 对纯文字元素使用指定字体的字形轮廓，支持应用自行加载的字体
     */
    @JvmStatic
    @JvmOverloads
    fun svg(
        svg: String, width: Int? = null, height: Int? = null, scale: Double = 1.0, font: Font? = null
    ): ImageEdit = svg(svg.toByteArray(), width, height, scale, font)

    /**
     * 从SVG文档字节创建可继续编辑的图片
     */
    @JvmStatic
    @JvmOverloads
    fun svg(
        svg: ByteArray, width: Int? = null, height: Int? = null, scale: Double = 1.0, font: Font? = null
    ): ImageEdit = ImageEdit(SvgDocument.render(SvgDocument.parse(svg), width, height, scale, font))

    /**
     * 使用SVG绘制图形，所有内容按指定倍率一次渲染
     */
    @JvmStatic
    @JvmOverloads
    fun svg(width: Int, height: Int, scale: Double = 1.0, draw: SvgCanvas.() -> Unit): ImageEdit {
        val root = SvgDocument.create(width, height)
        SvgCanvas(root).draw()
        return ImageEdit(SvgDocument.render(root, null, null, scale, null))
    }

    /**
     * 在同一张Java2D画布上绘制，调用[ImageEdit.encode]时才编码
     *
     * @param width 画布宽度，单位为像素
     * @param height 画布高度，单位为像素
     * @param opaque 为true时使用不含透明通道的RGB画布，初始背景为黑色
     * @param antialias 是否对绘制的图形启用抗锯齿
     */
    @JvmStatic
    @JvmOverloads
    fun canvas(
        width: Int,
        height: Int,
        opaque: Boolean = false,
        antialias: Boolean = true,
        draw: ImageCanvas.() -> Unit
    ): ImageEdit {
        checkImageSize(width, height)
        val image = BufferedImage(width, height, if (opaque) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB)
        ImageCanvas.render(image, antialias, draw)
        return edit(image)
    }

    /**
     * 按画布绘制规则测量文字，行距和字间距以像素为单位
     */
    @JvmStatic
    @JvmOverloads
    fun measureText(
        text: String,
        font: Font = font(),
        maxWidth: Int? = null,
        maxLines: Int = Int.MAX_VALUE,
        overflow: TextOverflow = TextOverflow.CLIP,
        lineSpacing: Int = 0,
        letterSpacing: Double = 0.0,
        fallback: List<Font> = emptyList()
    ): TextMetrics = TextWatermark.block(
        text, font, maxWidth, maxLines, overflow, lineSpacing, letterSpacing, fallback
    ).metrics

    /**
     * 优先在单词边界换行，超长单词按完整字符拆分，保留显式换行
     */
    @JvmStatic
    @JvmOverloads
    fun wrapText(
        text: String, font: Font = font(), maxWidth: Int, letterSpacing: Double = 0.0, fallback: List<Font> = emptyList()
    ): List<String> = TextWatermark.block(
        text, font, maxWidth, Int.MAX_VALUE, TextOverflow.CLIP, 0, letterSpacing, fallback
    ).lines.map { it.text }

    /**
     * 按单行宽度截断并添加省略号，宽度不足以绘制省略号时返回空串
     */
    @JvmStatic
    @JvmOverloads
    fun ellipsis(
        text: String, font: Font = font(), maxWidth: Int, letterSpacing: Double = 0.0, fallback: List<Font> = emptyList()
    ): String = TextWatermark.block(
        text, font, maxWidth, 1, TextOverflow.ELLIPSIS, 0, letterSpacing, fallback
    ).lines.first().text

    /**
     * 查询当前系统或容器可用的字体族名称
     */
    @JvmStatic
    fun availableFonts(): List<String> = ImageFonts.available.toList()

    /**
     * 优先选择指定字体族，其次按image.fontFamilies配置顺序查找，最后使用系统无衬线字体
     */
    @JvmStatic
    @JvmOverloads
    fun font(size: Int = 24, style: Int = Font.PLAIN, families: List<String> = emptyList()): Font =
        ImageFonts.font(size, style, families)

    /**
     * 加载TrueType或OpenType字体，不修改进程的全局字体配置
     */
    @JvmStatic
    @JvmOverloads
    fun loadFont(bytes: ByteArray, size: Int = 24): Font {
        require(size > 0)
        return Font.createFont(Font.TRUETYPE_FONT, bytes.inputStream()).deriveFont(size.toFloat())
    }

    /**
     * 从文件加载字体
     */
    @JvmStatic
    @JvmOverloads
    fun loadFont(path: Path, size: Int = 24): Font = loadFont(Files.readAllBytes(path), size)

    /**
     * 从文件加载字体
     */
    @JvmStatic
    @JvmOverloads
    fun loadFont(file: File, size: Int = 24): Font = loadFont(file.toPath(), size)

    /**
     * 读取静态图或多帧图片首帧的尺寸和透明通道信息
     *
     * @param bytes 原图文件的字节内容
     * @return 图片宽度、高度及是否包含透明通道
     */
    @JvmStatic
    fun info(bytes: ByteArray): Info = edit(bytes).info()

    /**
     * 创建千图成像任务，设置目标图和素材后可渲染或保存
     *
     * @return 可继续设置密度、子图尺寸和文件大小的拼图任务
     */
    @JvmStatic
    fun photoMosaic() = MosaicEdit()
}
