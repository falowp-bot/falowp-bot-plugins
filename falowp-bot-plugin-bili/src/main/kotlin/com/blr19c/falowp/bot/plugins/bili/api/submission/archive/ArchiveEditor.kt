package com.blr19c.falowp.bot.plugins.bili.api.submission.archive

import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode

/**
 * 本人稿件编辑,可直接调整videos的顺序、追加或移除分P
 */
class ArchiveEditor internal constructor(private val original: SubmissionDetail) {
    var title = original.archive.title
    var description = original.archive.description
    var cover = original.archive.cover
    var tid = original.archive.tid
    var tags = original.archive.tag.split(',')
    var onlySelf = original.archive.onlySelf == 1
    val videos = original.videos.toMutableList()

    internal fun body(archive: JsonNode, parts: JsonNode): Map<String, Any> = buildMap {
        (val aid, val previousDescription = description, val previousOnlySelf = onlySelf) = original.archive
        require(title.isNotBlank() && title.length <= 80 && description.length <= 2000)
        require(tid > 0 && tags.size in 1..10 && tags.all { it.isNotBlank() && ',' !in it })
        require(videos.isNotEmpty() && videos.distinctBy { it.cid }.size == videos.size)
        require(videos.all { it.title.isNotBlank() && it.title.length <= 80 })
        //只复制编辑接口接受的字段,缺失的可选设置不补默认值
        for (field in preserved) {
            val value = archive.path(field)
            if (!value.isMissingNode && !value.isNull) put(field, value)
        }
        put("aid", aid.toLong())
        put("title", title)
        put("tid", tid)
        put("tag", tags.joinToString(","))
        put("cover", cover)
        put("desc", description)
        if (description != previousDescription) remove("desc_v2")
        if (onlySelf != (previousOnlySelf == 1)) put("is_only_self", if (onlySelf) 1 else 0)
        put("web_os", 1)
        //分P改名或调序时保留平台附加字段,替换素材时不沿用旧字段
        val existing = parts.asIterable().associateBy { it.path("cid").asString("") }
        put("videos", videos.map { part ->
            (val cid, val filename, val title, val description) = part
            val previous = existing[cid]
            if (previous is ObjectNode && previous.path("filename").asString("") == filename) {
                previous.deepCopy().apply {
                    if (path("title").asString("") != title) put("title", title)
                    if (path("desc").asString("") != description) put("desc", description)
                }
            } else part.body()
        })
    }

    private companion object {
        val preserved = listOf(
            "staffs", "copyright", "source", "human_type2", "cover43", "desc_format_id", "desc_v2", "dynamic",
            "topic_id", "mission_id", "dtime", "is_only_self", "no_reprint", "recreate", "subtitle",
            "up_close_reply", "up_selection_reply", "up_close_danmu", "dolby", "lossless_music", "interactive",
            "act_reserve_create", "no_disturbance", "is_360", "neutral_mark"
        )
    }
}
