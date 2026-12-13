package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.client.BiliFilePart
import com.blr19c.falowp.bot.plugins.bili.api.client.requireId
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

/**
 * 动态正文组件,按传入顺序组合
 */
sealed class DynamicSegment(val text: String) {
    class Text(text: String) : DynamicSegment(text)

    class Mention(name: String, val uid: String) : DynamicSegment(name) {
        init {
            requireId(uid)
            require(name.isNotBlank())
        }
    }

    class Vote(title: String, val voteId: String) : DynamicSegment(title) {
        init {
            requireId(voteId)
            require(title.isNotBlank())
        }
    }

    internal fun body() = when (this) {
        is Text -> body(1, "")
        is Mention -> body(2, uid)
        is Vote -> body(4, voteId)
    }

    private fun body(type: Int, id: String) = mapOf("raw_text" to text, "type" to type, "biz_id" to id)
}

/**
 * 动态图片上传结果,大小单位为KB
 */
data class DynamicImage(
    @field:JsonProperty("image_url") val url: String,
    @field:JsonProperty("image_width") val width: Int,
    @field:JsonProperty("image_height") val height: Int,
    @field:JsonProperty("img_size") val size: Double? = null,
) {
    init {
        require(width > 0 && height > 0 && url.isNotBlank())
    }

    internal fun body() = mapOf("img_src" to url, "img_width" to width, "img_height" to height, "img_size" to size)
}

/**
 * 动态话题
 */
data class DynamicTopic(val id: Long, val name: String) {
    init {
        require(id > 0 && name.isNotBlank())
    }
}

enum class DynamicComments { OPEN, SELECTED, CLOSED }

/**
 * 发布动态,允许只有图片的动态
 */
data class DynamicPost(
    val contents: List<DynamicSegment> = emptyList(),
    val images: List<DynamicImage> = emptyList(),
    val topic: DynamicTopic? = null,
    val comments: DynamicComments = DynamicComments.OPEN,
) {
    internal fun body(publishAt: Instant? = null): Map<String, Any> {
        require(images.size <= 9) { "一条动态最多9张图片" }
        require(images.isNotEmpty() || contents.any { it.text.isNotBlank() }) { "动态不能为空" }
        require(contents.count { it is DynamicSegment.Vote } <= 1) { "一条动态只能包含一个投票" }
        val request = buildMap {
            put("scene", if (images.isEmpty()) 1 else 2)
            put("content", mapOf("contents" to contents.map { it.body() }))
            if (images.isNotEmpty()) put("pics", images.map { it.body() })
            topic?.let { (val id, val name) ->
                put("topic", mapOf("id" to id, "name" to name, "from_source" to "dyn.web.list"))
            }
            val options = buildMap {
                when (comments) {
                    DynamicComments.OPEN -> Unit
                    DynamicComments.SELECTED -> put("up_choose_comment", 1)
                    DynamicComments.CLOSED -> put("close_comment", 1)
                }
                publishAt?.let { put("timer_pub_time", it.epochSecond) }
            }
            if (options.isNotEmpty()) put("option", options)
        }
        return mapOf("dyn_req" to request)
    }
}

/**
 * 动态发布结果
 */
data class PublishedDynamic(val id: String, val type: Int?)

/**
 * 选项全部附图时创建图片投票,默认单选并持续三天
 */
data class DynamicVoteRequest(
    val title: String,
    val options: List<VoteOption>,
    val description: String = "",
    val choices: Int = 1,
    val durationSeconds: Long = 259200,
) {
    internal fun fields(): Map<String, String> = buildMap {
        require(title.isNotBlank() && options.size >= 2 && choices in 1..options.size && durationSeconds > 0)
        val images = options.all { it.image != null }
        require(images || options.none { it.image != null }) { "图片投票的每一项都需要图片" }
        put("info[title]", title)
        put("info[desc]", description)
        put("info[type]", if (images) "1" else "0")
        put("info[choice_cnt]", choices.toString())
        put("info[duration]", durationSeconds.toString())
        options.forEachIndexed { index, (val text, val image) ->
            put("info[options][$index][desc]", text)
            image?.let { put("info[options][$index][img_url]", it.url) }
        }
    }
}

data class VoteOption(val text: String, val image: DynamicImage? = null) {
    init {
        require(text.isNotBlank())
    }
}

internal const val IMAGE_LIMIT = 20 * 1024 * 1024

internal fun dynamicImageFile(bytes: ByteArray): BiliFilePart {
    require(bytes.size in 8..IMAGE_LIMIT) { "动态图片无效或超过20MB" }
    val format = when {
        bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> "jpeg"
        bytes.copyOf(8).contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)) -> "png"
        bytes.decodeToString(0, 6) in setOf("GIF87a", "GIF89a") -> "gif"
        else -> throw IllegalArgumentException("动态图片仅支持JPEG、PNG或GIF")
    }
    return BiliFilePart("file_up", "image.$format", "image/$format", bytes)
}

data class VoteDetail(
    val id: String, val title: String, val description: String, val options: List<VoteChoice>,
    val choices: Int, val participants: Long, val endTime: Long?
)

data class VoteChoice(val id: String, val text: String, val count: Long)

/**
 * 定时发布草稿,时间为Unix秒,request保留服务端原始草稿内容
 */
data class ScheduledDynamic(
    @field:JsonProperty("draft_id") val id: String,
    @field:JsonProperty("publish_time") val publishTime: Long,
    val type: Int,
    val request: String,
)
