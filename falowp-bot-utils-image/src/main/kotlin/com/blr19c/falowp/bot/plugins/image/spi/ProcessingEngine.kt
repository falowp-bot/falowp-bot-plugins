package com.blr19c.falowp.bot.plugins.image.spi

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import java.awt.image.BufferedImage

internal interface ProcessingEngine {
    fun raster(plan: EditPlan): BufferedImage

    fun process(plan: EditPlan, options: EncodeOptions): ByteArray

    fun info(plan: EditPlan): ImageUtils.Info
}
