package com.blr19c.falowp.bot.plugins.wordcloud

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import java.awt.Color
import java.awt.Font
import java.awt.Rectangle
import java.awt.RenderingHints
import java.util.BitSet
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 本地词云绘制，复用图片工具绘制文字，按词频从中心向外排布
 */
internal object WordCloudRenderer {
    private const val SIZE = 1000
    private const val CELL = 3
    private const val GRID = (SIZE + CELL - 1) / CELL
    private const val MAX_WORDS = 150
    private val colors = listOf(0x163D50, 0x236879, 0x328C90, 0x4A7886, 0x75A7A4, 0xBD8154)

    /**
     * 已排布的文字图片，矩形用于定位，碰撞检测使用实际字形
     */
    internal data class Placement(val image: BufferedImage, val bounds: Rectangle)

    /**
     * 将词频绘制为白底 PNG，没有可绘制词语时返回 null
     *
     * @param frequencies 词语及出现次数，忽略空词、非正数和超过 64 个字符的词语
     * @return 1000 × 1000 的 PNG 字节，最多展示词频最高的 150 个词语
     */
    fun render(frequencies: Map<String, Int>, checkActive: () -> Unit = {}): ByteArray? {
        val placements = layout(frequencies, checkActive)
        if (placements.isEmpty()) return null
        val canvas = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB)
        val graphics = canvas.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, SIZE, SIZE)
            placements.forEach { (image, bounds) ->
                graphics.drawImage(image, bounds.x, bounds.y, null)
            }
        } finally {
            graphics.dispose()
        }
        return ByteArrayOutputStream().use { output ->
            check(ImageIO.write(canvas, "png", output)) { "无法编码词云图片" }
            output.toByteArray()
        }
    }

    /**
     * 按词频排序后进行有界螺旋搜索，放不下的词语缩小后重试
     */
    internal fun layout(frequencies: Map<String, Int>, checkActive: () -> Unit = {}): List<Placement> {
        val words = frequencies.entries.asSequence()
            .filter { [word, count] -> count > 0 && word.isNotBlank() && word.length <= 64 && word.none(Char::isISOControl) }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(MAX_WORDS).toList()
        if (words.isEmpty()) return emptyList()
        val largest = words.first().value.toDouble()
        val placed = mutableListOf<Placement>()
        // 椭圆之外预先标为不可用，字形按网格检测并保留间距
        val occupied = BooleanArray(GRID * GRID) { index ->
            val x = (index % GRID * CELL - SIZE / 2.0) / 440
            val y = (index / GRID * CELL - SIZE / 2.0) / 350
            x * x + y * y > 1
        }
        for ([index, entry] in words.withIndex()) {
            var fontSize = (14 + 132 * (entry.value / largest).pow(0.85)).roundToInt()
            val vertical = index > 2 && index % 5 == 3
            checkActive()
            val original = wordImage(entry.key, fontSize, colors[index % colors.size], vertical)
            val originalSize = fontSize
            while (fontSize >= 12) {
                checkActive()
                val image = if (fontSize == originalSize) original else scale(original, fontSize.toDouble() / originalSize)
                if (image.width > SIZE - 80 || image.height > SIZE - 80) {
                    fontSize = (fontSize * 0.8).toInt()
                    continue
                }
                val cells = mask(image, checkActive)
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
        val bytes = ImageUtils.edit(text, Font(Font.SANS_SERIF, Font.BOLD, size), Color(color)).encode()
        val source = checkNotNull(ImageIO.read(bytes.inputStream()))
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
     * 缩小重试直接复用文字位图，避免重复 PNG 编解码和字体布局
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
        val cells = BitSet(GRID * GRID)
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
        if (image.width > SIZE - 80 || image.height > SIZE - 80) return null
        for (step in 0 until 3200) {
            if (step % 128 == 0) checkActive()
            val angle = step * 0.19 + index * 2.39996
            val radius = step * 0.18
            val x = (((SIZE - image.width) / 2.0 + cos(angle) * radius) / CELL).roundToInt()
            val y = (((SIZE - image.height) / 2.0 + sin(angle) * radius * 0.78) / CELL).roundToInt()
            if (x < 0 || y < 0 || x * CELL + image.width > SIZE || y * CELL + image.height > SIZE) continue
            val offset = y * GRID + x
            if (cells.none { occupied[offset + it] }) return Rectangle(x * CELL, y * CELL, image.width, image.height)
        }
        return null
    }
}
