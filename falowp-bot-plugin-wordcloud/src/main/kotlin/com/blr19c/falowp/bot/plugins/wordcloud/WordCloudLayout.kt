package com.blr19c.falowp.bot.plugins.wordcloud

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import java.awt.Color
import java.awt.Font
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.util.BitSet
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 词云排版。位置按网格搜索，碰撞检测只占用实际字形及其间距
 */
internal object WordCloudLayout {
    private const val WIDTH = 1080
    private const val HEIGHT = 828
    private const val CELL = 3
    private const val GRID = WIDTH / CELL
    private const val MAX_WORDS = 150
    private const val MIN_FONT = 21
    private val colors = listOf(0xffe8a5, 0x84ebed, 0xffabc8, 0xb6acff, 0xfff9ee, 0x8bcaff, 0xc3afff, 0xffbe9b)

    data class Placement(val image: BufferedImage, val bounds: Rectangle)

    /**
     * 按词频排序后进行有界螺旋搜索，放不下的词语缩小后重试
     */
    fun layout(frequencies: Map<String, Int>, checkActive: () -> Unit = {}): List<Placement> {
        val words = frequencies.entries.asSequence()
            .filter { [word, count] -> count > 0 && word.isNotBlank() && word.length <= 64 && word.none(Char::isISOControl) }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_WORDS).toList()
        if (words.isEmpty()) return emptyList()
        val largest = words.first().value.toDouble()
        // 词频接近时按总字数分配字号，避免先排入的几个词占满画布
        val weights = words.map { (it.value / largest).pow(0.72) }
        val units = words.indices.sumOf { weights[it] * weights[it] * words[it].key.length }
        val peak = sqrt(WIDTH * HEIGHT * 0.65 / units).coerceIn(26.0, 158.0)
        val placed = mutableListOf<Placement>()
        // 椭圆之外预先标为不可用，字形按网格检测并保留间距
        val occupied = BooleanArray(GRID * (HEIGHT / CELL)) { index ->
            val x = (index % GRID * CELL - WIDTH / 2.0) / 536
            val y = (index / GRID * CELL - HEIGHT / 2.0) / 410
            x * x + y * y > 1
        }
        for ([index, entry] in words.withIndex()) {
            val word = entry.key
            val size = (24 + (peak - 24) * weights[index]).roundToInt()
            val vertical = index > 2 && index % 5 == 3 && word.length <= 8
            val originalSize = minOf(size, 12 + WIDTH / word.length)
            var fontSize = originalSize
            checkActive()
            val original = wordImage(word, originalSize, colors[index % colors.size], vertical)
            val minSize = if (placed.isEmpty()) 12 else MIN_FONT
            while (fontSize >= minSize) {
                checkActive()
                val image = if (fontSize == originalSize) original else scale(original, fontSize.toDouble() / originalSize)
                if (image.width > WIDTH || image.height > HEIGHT) {
                    fontSize = (fontSize * 0.8).toInt()
                    continue
                }
                val cells = mask(image, checkActive)
                if (cells.isEmpty()) break
                val bounds = position(image, cells, occupied, index, checkActive)
                if (bounds != null) {
                    val offset = bounds.y / CELL * GRID + bounds.x / CELL
                    cells.forEach { occupied[offset + it] = true }
                    placed.add(Placement(image, bounds))
                    break
                }
                fontSize = (fontSize * 0.8).toInt()
            }
        }
        return placed
    }

    /**
     * 中文竖排保持字形直立，其余竖排词语旋转整张文字图片
     */
    private fun wordImage(word: String, size: Int, color: Int, vertical: Boolean): BufferedImage {
        val stacked = vertical && word.all { it.code in 0x3400..0x9FFF }
        val text = if (stacked) word.toCharArray().joinToString("\n") else word
        val source = ImageUtils.edit(text, ImageUtils.font(size, Font.BOLD), Color(color)).toBufferedImage()
        val rotate = vertical && !stacked
        val image = BufferedImage(
            (if (rotate) source.height else source.width) + CELL * 4,
            (if (rotate) source.width else source.height) + CELL * 4,
            BufferedImage.TYPE_INT_ARGB
        )
        val graphics = image.createGraphics()
        try {
            graphics.translate(CELL * 2, CELL * 2)
            if (rotate) {
                graphics.translate(source.height, 0)
                graphics.rotate(Math.PI / 2)
            }
            graphics.drawImage(source, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        return image
    }

    /**
     * 缩小重试直接复用文字位图，避免重复字体布局
     */
    private fun scale(source: BufferedImage, factor: Double): BufferedImage {
        val width = (source.width * factor).toInt().coerceAtLeast(1)
        val height = (source.height * factor).toInt().coerceAtLeast(1)
        val result = BufferedImage(width + CELL * 4, height + CELL * 4, BufferedImage.TYPE_INT_ARGB)
        val graphics = result.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            graphics.drawImage(source, CELL * 2, CELL * 2, width, height, null)
        } finally {
            graphics.dispose()
        }
        return result
    }

    /**
     * 将非透明字形转换为占用网格，并向外扩展一格作为词间距
     */
    private fun mask(image: BufferedImage, checkActive: () -> Unit): IntArray {
        val cells = BitSet(GRID * (image.height / CELL + 1))
        for (y in 0 until image.height) {
            if (y % 16 == 0) checkActive()
            for (x in 0 until image.width) {
                if (image.getRGB(x, y) ushr 24 == 0) continue
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        cells.set((y / CELL + dy) * GRID + x / CELL + dx)
                    }
                }
            }
        }
        return cells.stream().toArray()
    }

    /**
     * 使用不同起始角度从中心向外搜索，允许词语外接矩形交叠但字形不能相碰
     */
    private fun position(image: BufferedImage, cells: IntArray, occupied: BooleanArray, index: Int, checkActive: () -> Unit): Rectangle? {
        for (step in 0 until 3200) {
            if (step % 128 == 0) checkActive()
            val angle = step * 0.19 + index * 2.39996
            val radius = step * 0.17
            val x = (((WIDTH - image.width) / 2.0 + cos(angle) * radius) / CELL).roundToInt()
            val y = (((HEIGHT - image.height) / 2.0 + sin(angle) * radius * 0.78) / CELL).roundToInt()
            if (x < 0 || y < 0 || x * CELL + image.width > WIDTH || y * CELL + image.height > HEIGHT) continue
            val offset = y * GRID + x
            if (cells.none { occupied[offset + it] }) return Rectangle(x * CELL, y * CELL, image.width, image.height)
        }
        return null
    }
}
