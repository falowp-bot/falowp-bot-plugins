package com.blr19c.falowp.bot.plugins.image.help

import com.blr19c.falowp.bot.plugins.image.ImageCanvas
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.system.plugin.PluginUtils
import com.blr19c.falowp.bot.system.plugin.help.CommonHelpRenderer
import com.blr19c.falowp.bot.system.plugin.help.HelpPage
import com.blr19c.falowp.bot.system.plugin.help.help
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Color

/**
 * 本地帮助渲染器，按内容计算画布高度后一次绘制并编码
 */
@PluginUtils
internal object ImageHelp : CommonHelpRenderer {
    override val order = 100

    override suspend fun renderHelp(page: HelpPage): ByteArray = withContext(Dispatchers.Default) {
        val content = when (page) {
            is HelpPage.Detail -> page.content
            is HelpPage.Menu -> help {
                for ([tag, items] in page.groups) {
                    section(tag) { badges(*items.map { it.name }.toTypedArray()) }
                }
                if (page.groups.isEmpty()) text("暂无可展示的功能")
            }
        }
        val accent = Color(content.accent)
        val layout = HelpLayout(accent, (page as? HelpPage.Detail)?.item?.resourceDirectory)
        val header = layout.header(page.title, content.hero)
        val body = layout.blocks(content.blocks, 732)
        val top = 32 + header.height + 20
        val height = top + if (body.height == 0) 12 else body.height + 92
        ImageUtils.canvas(860, height, opaque = true) {
            background(linearGradient(0, 0, width, height, accent.tint(13), Color(0xeff3ff)))
            header.draw(this, 56, 32)
            if (body.height > 0) {
                rect(32, top, 796, body.height + 60, Color.WHITE, radius = 26)
                body.draw(this, 64, top + 30)
            }
        }.encodePng(compression = 1)
    }
}

/**
 * 按主题色在白底上的占比生成浅色背景
 */
internal fun Color.tint(percent: Int = 8): Color {
    fun channel(value: Int) = 255 - (255 - value) * percent / 100
    return Color(channel(red), channel(green), channel(blue))
}

/**
 * 已测量的内容块，绘制时坐标相对于父容器
 */
internal class HelpPart(val height: Int, val draw: ImageCanvas.(Int, Int) -> Unit)

/**
 * 垂直排版，空内容不占用间距
 */
internal fun stack(parts: List<HelpPart>, gap: Int): HelpPart {
    val visible = parts.filter { it.height > 0 }
    val height = visible.sumOf { it.height } + (visible.size - 1).coerceAtLeast(0) * gap
    return HelpPart(height) { x, y ->
        var top = y
        for (part in visible) {
            part.draw(this, x, top)
            top += part.height + gap
        }
    }
}
