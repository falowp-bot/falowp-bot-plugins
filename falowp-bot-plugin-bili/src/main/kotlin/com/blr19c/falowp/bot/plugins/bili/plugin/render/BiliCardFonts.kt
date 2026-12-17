package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import java.awt.Font
import java.util.Locale

/**
 * 优先沿用 image 的字体配置。未指定字体时，B站卡片在安装了苹方的环境使用苹方
 */
internal object BiliCardFonts {
    private val primary by lazy {
        val configured = ImageUtils.font()
        if (configured.family == Font.SANS_SERIF) ImageUtils.font(families = listOf("PingFang SC")) else configured
    }

    /**
     * 仅纯英文、时间和编号使用 San Francisco，避免混排时缺失中文
     */
    private val latinFace by lazy {
        if (primary.getFamily(Locale.ROOT) != "PingFang SC") return@lazy primary
        sequenceOf("SF Pro Text", "SF Pro", ".AppleSystemUIFont")
            .map { Font(it, Font.PLAIN, 1) }
            .firstOrNull { it.family != Font.DIALOG } ?: primary
    }

    fun font(size: Int, style: Int = Font.PLAIN): Font = primary.deriveFont(style, size.toFloat())

    fun latin(size: Int, style: Int = Font.PLAIN): Font = latinFace.deriveFont(style, size.toFloat())
}
