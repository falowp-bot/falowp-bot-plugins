package com.blr19c.falowp.bot.plugins.image.help

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.TextAlign
import com.blr19c.falowp.bot.plugins.image.TextOverflow
import com.blr19c.falowp.bot.plugins.image.engine.render.TextWatermark
import com.blr19c.falowp.bot.system.plugin.help.HelpAlign
import com.blr19c.falowp.bot.system.plugin.help.HelpBlock
import com.blr19c.falowp.bot.system.plugin.help.HelpHero
import com.blr19c.falowp.bot.system.plugin.help.HelpTextStyle
import com.blr19c.falowp.bot.system.plugin.help.HelpTone
import com.blr19c.falowp.bot.system.readResource
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup
import org.jsoup.nodes.TextNode
import java.awt.Color
import java.awt.Font
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * 帮助内容排版，每次渲染独立计算文字、插图及嵌套容器的尺寸
 */
internal class HelpLayout(private val accent: Color, private val directory: String?) {
    private val ink = Color(0x19253f)
    private val muted = Color(0x52617d)
    private val border = Color(0xe6eaf3)

    suspend fun header(title: String, hero: HelpHero?): HelpPart {
        if (hero == null) {
            val name = paragraph(title, 674, 36, ink, bold = true)
            val height = maxOf(56, name.height)
            return HelpPart(height) { x, y ->
                logo(x, y + (height - 56) / 2, 56)
                name.draw(this, x + 74, y + (height - name.height) / 2)
            }
        }
        val art = hero.image?.let { loadImage(it, 252, 180) }
        val width = if (art == null) 748 else 476
        val heading = stack(buildList {
            if (hero.label.isNotBlank()) add(paragraph(hero.label, width, 19, accent, bold = true, spacing = 3.0))
            add(paragraph(hero.title, width, 48, ink, bold = true))
            if (hero.subtitle.isNotBlank()) add(paragraph(hero.subtitle, width, 23))
        }, 8)
        val height = maxOf(174, heading.height, art?.height ?: 0)
        return HelpPart(height) { x, y ->
            heading.draw(this, x, y + (height - heading.height) / 2)
            if (art != null) image(art, x + 622 - art.width / 2, y + (height - art.height) / 2)
        }
    }

    suspend fun blocks(values: List<HelpBlock>, width: Int, gap: Int = 28): HelpPart {
        val parts = values.map { block ->
            when (block) {
                is HelpBlock.Text -> {
                    val align = TextAlign.valueOf(block.align.name)
                    when (block.style) {
                        HelpTextStyle.BODY -> paragraph(block.value, width, 23, align = align)
                        HelpTextStyle.STRONG -> paragraph(block.value, width, 23, ink, bold = true, align = align)
                        HelpTextStyle.CAPTION -> paragraph(block.value, width, 19, align = align)
                    }
                }
                is HelpBlock.Section -> {
                    val title = paragraph(block.title, width - 20, 27, ink, bold = true)
                    val heading = HelpPart(title.height) { x, y ->
                        rect(x, y, 6, title.height, accent, 3)
                        title.draw(this, x + 20, y)
                    }
                    stack(listOf(heading, blocks(block.blocks, width, 16)), 16)
                }
                is HelpBlock.Item -> item(block, width)
                is HelpBlock.Image -> illustration(block, width)
                is HelpBlock.Note -> {
                    val color = color(block.tone)
                    val text = paragraph(block.value, width - 40, 22, color)
                    panel(text, width, color.tint(), 20, 15)
                }
                is HelpBlock.Code -> code(block.value, width)
                is HelpBlock.Badges -> badges(block, width)
                is HelpBlock.Steps -> steps(block, width)
                is HelpBlock.Table -> table(block, width)
                is HelpBlock.Grid -> grid(block, width)
                HelpBlock.Divider -> HelpPart(2) { x, y -> rect(x, y, width, 2, border) }
                is HelpBlock.Html -> paragraph(description(block.value), width, 23, ink)
            }
        }
        return stack(parts, gap)
    }

    /**
     * 复用测量时生成的字形布局，预留行高使不同字母和中文混排时仍保持间距
     */
    private fun paragraph(
        value: String,
        width: Int,
        size: Int,
        color: Color = muted,
        bold: Boolean = false,
        spacing: Double = 0.0,
        font: Font = ImageUtils.font(size, if (bold) Font.BOLD else Font.PLAIN),
        align: TextAlign = TextAlign.LEFT
    ): HelpPart {
        val available = width.coerceAtLeast(1)
        val block = TextWatermark.block(value, font, available, Int.MAX_VALUE, TextOverflow.CLIP, 6, spacing, emptyList())
        val height = maxOf(block.metrics.height, size * 4 / 3)
        return HelpPart(height) { x, y ->
            draw {
                paint = color
                clipRect(x, y, available, height)
                block.draw(this, x, y + (height - block.metrics.height) / 2, available, align)
            }
        }
    }

    /**
     * 字形边界不包含行首空格，代码缩进按等宽字体的空格宽度单独保留
     */
    private fun code(value: String, width: Int): HelpPart {
        val font = Font(Font.MONOSPACED, Font.PLAIN, 23)
        val space = TextWatermark.layout(" ", font, emptyList()).advance
        val inner = width - 44
        val lines = value.replace("\t", "    ").lines().map { line ->
            val content = line.trimStart(' ')
            val indent = ((line.length - content.length) * space).roundToInt().coerceAtMost(inner / 2)
            val text = paragraph(content, inner - indent, 23, Color.WHITE, font = font)
            HelpPart(text.height) { x, y -> text.draw(this, x + indent, y) }
        }
        return panel(stack(lines, 4), width, Color(0x23304b), 22, 16)
    }

    private fun panel(part: HelpPart, width: Int, background: Color, left: Int, top: Int): HelpPart {
        val height = part.height + 2 * top
        return HelpPart(height) { x, y ->
            rect(x, y, width, height, background, 14)
            part.draw(this, x + left, y + top)
        }
    }

    private fun item(item: HelpBlock.Item, width: Int): HelpPart {
        val horizontal = width >= 420
        val left = if (horizontal) width * 39 / 100 else width
        val name = paragraph(item.name, left, 23, ink, bold = true)
        val detail = paragraph(item.description, if (horizontal) width - left - 20 else width, 23)
        if (!horizontal) return stack(listOf(name, detail), 6)
        return HelpPart(maxOf(name.height, detail.height)) { x, y ->
            name.draw(this, x, y)
            detail.draw(this, x + left + 20, y)
        }
    }

    private fun steps(steps: HelpBlock.Steps, width: Int): HelpPart {
        val diameter = maxOf(32, 12 + steps.steps.size.toString().length * 13)
        return stack(steps.steps.mapIndexed { index, value ->
            val number = paragraph((index + 1).toString(), diameter, 19, Color.WHITE, bold = true, align = TextAlign.CENTER)
            val line = paragraph(value, width - diameter - 14, 23, ink)
            HelpPart(maxOf(diameter, line.height)) { x, y ->
                circle(x + diameter / 2, y + diameter / 2, diameter / 2, accent)
                number.draw(this, x, y + (diameter - number.height) / 2)
                line.draw(this, x + diameter + 14, y + (diameter - line.height).coerceAtLeast(0) / 2)
            }
        }, 10)
    }

    /**
     * 按实际文字宽度装入当前行，过长的单个标签独占一行并换行
     */
    private fun badges(badges: HelpBlock.Badges, width: Int): HelpPart {
        val tone = color(badges.tone)
        val font = ImageUtils.font(21, Font.BOLD)
        val rows = mutableListOf<HelpPart>()
        val row = mutableListOf<Pair<Int, HelpPart>>()
        var offset = 0
        fun finishRow() {
            val parts = row.toList()
            rows.add(HelpPart(parts.maxOf { it.second.height }) { x, y ->
                for ([left, part] in parts) part.draw(this, x + left, y)
            })
            row.clear()
            offset = 0
        }
        for (label in badges.labels) {
            val size = minOf(width, ImageUtils.measureText(label, font).width + 36)
            if (offset + size > width && row.isNotEmpty()) finishRow()
            val text = paragraph(label, size - 36, 21, tone, font = font, align = TextAlign.CENTER)
            val height = text.height + 12
            row.add(offset to HelpPart(height) { x, y ->
                rect(x, y, size, height, tone.tint(), 22)
                text.draw(this, x + 18, y + 6)
            })
            offset += size + 12
        }
        if (row.isNotEmpty()) finishRow()
        return stack(rows, 12)
    }

    /**
     * 表格按行测量，以最高的单元格决定行高
     */
    private fun table(table: HelpBlock.Table, width: Int): HelpPart {
        val cellWidth = width / table.headers.size
        val padding = if (cellWidth < 140) 8 else 16
        val rows = (listOf(table.headers) + table.rows).mapIndexed { index, row ->
            val header = index == 0
            val cells = row.map {
                if (header) paragraph(it, cellWidth - padding * 2, 21, muted, bold = true)
                else paragraph(it, cellWidth - padding * 2, 22, ink)
            }
            val height = cells.maxOf { it.height } + 24
            HelpPart(height) { x, y ->
                rect(x, y, width, height, if (header) Color(0xedf1fa) else Color(0xf8faff))
                if (index > 1) rect(x, y, width, 1, border)
                cells.forEachIndexed { column, cell ->
                    cell.draw(this, x + column * cellWidth + padding, y + (height - cell.height) / 2)
                }
            }
        }
        val body = stack(rows, 0)
        return HelpPart(body.height) { x, y ->
            clip(RoundRectangle2D.Double(x.toDouble(), y.toDouble(), width.toDouble(), body.height.toDouble(), 28.0, 28.0)) {
                body.draw(this, x, y)
            }
        }
    }

    /**
     * 窄容器中自动减少列数，同一行共用背景高度
     */
    private suspend fun grid(grid: HelpBlock.Grid, width: Int): HelpPart {
        val columns = minOf(grid.columns, maxOf(1, width / 200))
        val cardWidth = (width + 16) / columns - 16
        val inner = cardWidth - 40
        require(inner > 0) { "帮助卡片嵌套过深" }
        val rows = grid.cards.chunked(columns).map { row ->
            val cells = row.map { (val title, val tone, val content = blocks) ->
                val heading = paragraph(title, inner, 24, color(tone), bold = true)
                stack(listOf(heading, blocks(content, inner, 10)), 10)
            }
            val height = cells.maxOf { it.height } + 40
            HelpPart(height) { x, y ->
                cells.forEachIndexed { index, cell ->
                    val left = x + index * (cardWidth + 16)
                    rect(left, y, cardWidth, height, color(row[index].tone).tint(), 16)
                    cell.draw(this, left + 20, y + 20)
                }
            }
        }
        return stack(rows, 16)
    }

    private fun color(tone: HelpTone): Color = when (tone) {
        HelpTone.PRIMARY -> accent
        HelpTone.INFO -> Color(0x365fbe)
        HelpTone.SUCCESS -> Color(0x10785d)
        HelpTone.WARNING -> Color(0x985307)
        HelpTone.ERROR -> Color(0xbc3541)
    }

    private suspend fun illustration(block: HelpBlock.Image, width: Int): HelpPart {
        val art = loadImage(block.path, block.width?.coerceAtMost(width) ?: width, 640, block.width != null)
            ?: return paragraph(block.alt, width, 22, align = TextAlign.valueOf(block.align.name))
        val offset = when (block.align) {
            HelpAlign.LEFT -> 0
            HelpAlign.CENTER -> (width - art.width) / 2
            HelpAlign.RIGHT -> width - art.width
        }
        return HelpPart(art.height) { x, y -> image(art, x + offset, y) }
    }

    private suspend fun loadImage(path: String, width: Int, height: Int, upscale: Boolean = true): BufferedImage? {
        if (directory == null) return null
        return try {
            val limit = 16 * 1024 * 1024
            val bytes = readResource("$directory/$path") { it.readNBytes(limit + 1) }
            require(bytes.size <= limit) { "帮助图片过大" }
            val edit = ImageUtils.edit(bytes)
            if (upscale || edit.info().let { (val w = width, val h = height) -> w > width || h > height }) edit.fit(width, height)
            edit.toBufferedImage()
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 原始 HTML 在画布中保留可读段落、列表及图片说明
     */
    private fun description(html: String): String {
        val body = Jsoup.parseBodyFragment(html).body()
        body.select("style,script,template").remove()
        body.select("img").forEach { it.replaceWith(TextNode(it.attr("alt"))) }
        body.select("li").forEach { it.prependChild(TextNode("• ")) }
        body.select("p,div,li,h1,h2,h3,h4,tr,pre").forEach { it.appendChild(TextNode("\n")) }
        return body.wholeText().lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() }.joinToString("\n").ifEmpty { "暂无使用说明" }
    }
}
