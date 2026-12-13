package com.blr19c.falowp.bot.plugins.bili.api.video

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonSetter
import com.fasterxml.jackson.annotation.Nulls

/**
 * 视频预览拼图,index首项为占位符,后续时间单位为秒
 */
data class VideoSnapshots(
    @field:JsonProperty("img_x_len") val columns: Int,
    @field:JsonProperty("img_y_len") val rows: Int,
    @field:JsonProperty("img_x_size") val width: Int,
    @field:JsonProperty("img_y_size") val height: Int,
    @field:JsonProperty("image") val images: List<String>,
    @field:JsonSetter(nulls = Nulls.AS_EMPTY) val index: List<Int> = emptyList(),
    @field:JsonProperty("pvdata")
    @field:JsonSetter(nulls = Nulls.AS_EMPTY)
    val timelineUrl: String = "",
) {
    init {
        require(columns > 0 && rows > 0 && width > 0 && height > 0)
        require(index.zipWithNext().all { [a, b] -> a <= b })
        require(timelineUrl.none(Char::isISOControl) && images.all { it.none(Char::isISOControl) }) { "预览地址包含控制字符" }
    }

    internal fun withAbsoluteUrls(): VideoSnapshots {
        if (!timelineUrl.startsWith("//") && images.none { it.startsWith("//") }) return this
        return copy(images = images.map { it.absoluteUrl() }, timelineUrl = timelineUrl.absoluteUrl())
    }

    private fun String.absoluteUrl() = if (startsWith("//")) "https:$this" else this

    /**
     * 定位播放时间对应的预览图,返回拼图地址和像素裁剪区域
     */
    @Suppress("unused")
    fun frameAt(seconds: Int): SnapshotFrame? {
        require(seconds >= 0)
        if (index.size < 2) return null
        val position = index.binarySearch(seconds, fromIndex = 1).let { if (it < 0) -it - 2 else it }
        if (position < 1) return null
        val frame = position - 1
        val image = images.getOrNull(frame / columns / rows) ?: return null
        val url = image.absoluteUrl()
        return SnapshotFrame(url, index[position], frame % columns * width, frame / columns % rows * height, width, height)
    }
}

/**
 * 拼图中的单帧预览
 */
data class SnapshotFrame(val url: String, val seconds: Int, val x: Int, val y: Int, val width: Int, val height: Int)
