@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.editor

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import com.blr19c.falowp.bot.plugins.bili.api.video.SubtitleDocument
import com.blr19c.falowp.bot.system.json.Json
import com.fasterxml.jackson.annotation.JsonAlias

/**
 * 创作中心字幕管理,同一分P和语言使用同一个编辑入口
 */
class SubtitleApi internal constructor(private val request: BiliRequestExecutor) {
    suspend fun list(cid: String, page: PageRequest = PageRequest()): PageResult<CreatorSubtitle> {
        requireId(cid)
        val result = request.read(
            "/x/v2/dm/subtitle/search/cid",
            parameters("oid" to cid, "type" to 1, "pn" to page.number, "ps" to page.size), authenticated = true
        )
        val rows = result.path("subtitles")
        val items = if (rows.isNull || result.isNull) emptyList() else decodeResponse<List<CreatorSubtitle>>(rows)
        val count = result.path("page").path("count").takeIf { it.isIntegralNumber }?.asLong()
        return PageResult(items, page, count)
    }

    /**
     * 默认仅保存草稿,submit为true时才提交审核
     */
    suspend fun save(
        aid: String, cid: String, language: String, document: SubtitleDocument,
        submit: Boolean = false, sign: Boolean = false
    ) {
        requireId(aid)
        requireId(cid)
        require(language.isNotBlank() && document.body.isNotEmpty())
        require(document.body.zipWithNext().all { [left, right] -> left.to <= right.from }) { "字幕时间轴存在重叠" }
        request.write(
            "/x/v2/dm/subtitle/draft/save", parameters(
                "type" to 1, "aid" to aid, "oid" to cid, "lan" to language,
                "data" to Json.toJsonString(document), "submit" to submit, "sign" to sign
            )
        )
    }

    suspend fun delete(cid: String, subtitleId: String) {
        requireId(cid)
        requireId(subtitleId)
        request.write("/x/v2/dm/subtitle/del", parameters("oid" to cid, "subtitle_id" to subtitleId))
    }
}

data class CreatorSubtitle(
    @param:JsonAlias("subtitle_id", "id_str") val id: String,
    val lan: String,
    val status: Int? = null,
    @param:JsonAlias("subtitle_url") val url: String = ""
)
