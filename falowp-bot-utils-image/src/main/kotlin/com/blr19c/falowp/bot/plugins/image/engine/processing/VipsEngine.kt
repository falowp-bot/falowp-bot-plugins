package com.blr19c.falowp.bot.plugins.image.engine.processing

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.plugins.image.runtime.vips.VipsOperations
import com.blr19c.falowp.bot.plugins.image.runtime.vips.VipsPipeline
import com.blr19c.falowp.bot.plugins.image.spi.EditPlan
import com.blr19c.falowp.bot.plugins.image.spi.EncodeOptions
import com.blr19c.falowp.bot.plugins.image.spi.ProcessingEngine
import com.blr19c.falowp.bot.plugins.image.spi.ThumbnailEngine
import java.awt.image.BufferedImage
import java.lang.foreign.Arena

/**
 * libvips图像处理
 */
internal class VipsEngine(private val ops: VipsOperations) : ProcessingEngine, ThumbnailEngine {

    override fun thumbnail(bytes: ByteArray, size: Int, format: ImageUtils.Format, quality: Int): ByteArray =
        Arena.ofConfined().use { arena ->
            val task = VipsPipeline(ops, arena)
            task.encode(task.thumbnail(bytes, size), EncodeOptions(format, quality))
        }

    override fun raster(plan: EditPlan): BufferedImage = Arena.ofConfined().use { arena ->
        val task = VipsPipeline(ops, arena)
        task.toBufferedImage(task.render(plan))
    }

    override fun process(plan: EditPlan, options: EncodeOptions): ByteArray = Arena.ofConfined().use { arena ->
        val task = VipsPipeline(ops, arena)
        task.encode(task.render(plan), options)
    }

    override fun info(plan: EditPlan): ImageUtils.Info = Arena.ofConfined().use { arena ->
        val task = VipsPipeline(ops, arena)
        task.info(task.render(plan))
    }
}
