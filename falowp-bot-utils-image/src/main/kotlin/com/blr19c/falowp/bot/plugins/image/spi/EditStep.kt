package com.blr19c.falowp.bot.plugins.image.spi

import com.blr19c.falowp.bot.plugins.image.JoinAlign
import java.awt.Color
import java.awt.Paint

internal sealed interface EditStep {
    data class Resize(val width: Int, val height: Int) : EditStep
    data class Fit(val width: Int, val height: Int) : EditStep
    data class Cover(val width: Int, val height: Int) : EditStep
    data class Crop(val x: Int, val y: Int, val width: Int, val height: Int) : EditStep
    data class Rotate(val degrees: Double) : EditStep
    data object FlipHorizontal : EditStep
    data object FlipVertical : EditStep
    data class Pad(val left: Int, val top: Int, val right: Int, val bottom: Int) : EditStep
    data object Grayscale : EditStep
    data object Invert : EditStep
    data class Adjust(val brightness: Int, val contrast: Double) : EditStep
    data class Threshold(val level: Int) : EditStep
    data class Blur(val sigma: Double) : EditStep
    data class Flatten(val color: Color) : EditStep
    data class Tint(val saturation: Double, val hue: Double) : EditStep
    data class Opacity(val factor: Double) : EditStep
    data object Sharpen : EditStep
    data class Median(val size: Int) : EditStep
    data class Pixelate(val blockSize: Int) : EditStep
    class Overlay(val image: EditPlan, val x: Int, val y: Int) : EditStep
    class Join(val images: List<EditPlan>, val vertical: Boolean, val gap: Int, val align: JoinAlign) : EditStep
    class Mask(val image: EditPlan) : EditStep
    class Round(val radius: Int) : EditStep
    data object Circle : EditStep
    class Border(val size: Int, val color: Color, val radius: Int) : EditStep
    class Gradient(val paint: Paint) : EditStep
    class Shadow(val x: Int, val y: Int, val sigma: Double, val color: Color) : EditStep
}
