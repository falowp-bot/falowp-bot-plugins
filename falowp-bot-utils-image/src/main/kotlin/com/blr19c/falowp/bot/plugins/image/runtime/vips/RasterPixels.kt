package com.blr19c.falowp.bot.plugins.image.runtime.vips

import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.awt.image.SinglePixelPackedSampleModel
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_BYTE

/**
 * 将Java2D像素逐行写入原生缓冲区，额外的堆内存只与行宽有关
 * 常用画布直接读取整数像素，预乘透明度和其他色彩模型交给getRGB转换
 */
internal object RasterPixels {
    fun copy(image: BufferedImage, bands: Int, arena: Arena): MemorySegment {
        val width = image.width
        val row = ByteArray(Math.multiplyExact(width, bands))
        val memory = arena.allocate(row.size.toLong() * image.height)
        val raster = image.raster
        val direct = image.type == BufferedImage.TYPE_INT_ARGB || image.type == BufferedImage.TYPE_INT_RGB
        val pixels = if (direct) (raster.dataBuffer as DataBufferInt).data else IntArray(width)
        val model = if (direct) raster.sampleModel as SinglePixelPackedSampleModel else null
        val base = if (model == null) 0 else raster.dataBuffer.offset +
                model.getOffset(-raster.sampleModelTranslateX, -raster.sampleModelTranslateY)
        val stride = model?.scanlineStride ?: 0
        for (y in 0 until image.height) {
            if (!direct) image.getRGB(0, y, width, 1, pixels, 0, width)
            val start = base + y * stride
            var i = 0
            for (x in start until start + width) {
                val pixel = pixels[x]
                row[i++] = (pixel ushr 16).toByte()
                row[i++] = (pixel ushr 8).toByte()
                row[i++] = pixel.toByte()
                if (bands == 4) row[i++] = (pixel ushr 24).toByte()
            }
            MemorySegment.copy(row, 0, memory, JAVA_BYTE, y.toLong() * row.size, row.size)
        }
        return memory
    }
}
