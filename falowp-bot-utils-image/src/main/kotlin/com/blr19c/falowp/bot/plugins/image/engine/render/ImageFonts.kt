package com.blr19c.falowp.bot.plugins.image.engine.render

import com.blr19c.falowp.bot.plugins.image.ImageConfig
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.util.Locale

/**
 * 只在首次使用时查询当前运行环境，跳过不存在的字体，避免被Java静默替换为Dialog
 */
internal object ImageFonts {
    private val environment by lazy { GraphicsEnvironment.getLocalGraphicsEnvironment() }
    val available by lazy { environment.getAvailableFontFamilyNames(Locale.ROOT).toList() }
    private val names by lazy {
        (available + environment.availableFontFamilyNames).associateBy { it.lowercase(Locale.ROOT) }
    }

    private fun resolve(families: List<String>) =
        families.mapNotNull { names[it.trim().lowercase(Locale.ROOT)] }.distinct()

    val preferred by lazy { resolve(ImageConfig.fontFamilies) }

    val fallback by lazy { preferred.map { Font(it, Font.PLAIN, 1) } }

    fun font(size: Int, style: Int, families: List<String>): Font {
        require(size > 0)
        val name = resolve(families).firstOrNull() ?: preferred.firstOrNull() ?: Font.SANS_SERIF
        return Font(name, style, size)
    }
}
