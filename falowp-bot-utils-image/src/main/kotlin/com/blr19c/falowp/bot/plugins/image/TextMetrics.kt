package com.blr19c.falowp.bot.plugins.image

/**
 * 排版后的像素范围，baseline为首行基线距文字块顶部的距离
 */
data class TextMetrics(val width: Int, val height: Int, val baseline: Int, val lineCount: Int)

enum class TextAlign { LEFT, CENTER, RIGHT }

enum class TextOverflow { CLIP, ELLIPSIS }
