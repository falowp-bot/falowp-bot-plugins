@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.video

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * BCC字幕文件,时间单位为秒
 */
data class SubtitleDocument(
    val body: List<SubtitleLine>,
    @field:JsonProperty("font_size") val fontSize: Double = 0.4,
    @field:JsonProperty("font_color") val fontColor: String = "#FFFFFF",
    @field:JsonProperty("background_alpha") val backgroundAlpha: Double = 0.5,
    @field:JsonProperty("background_color") val backgroundColor: String = "#9C27B0",
    @field:JsonProperty("Stroke") val stroke: String = "none",
)

data class SubtitleLine(val from: Double, val to: Double, val content: String, val location: Int = 2) {
    init {
        require(from.isFinite() && to.isFinite() && from >= 0 && to > from)
        require(location in 1..9 && content.isNotBlank()) { "字幕位置或内容无效" }
    }
}
