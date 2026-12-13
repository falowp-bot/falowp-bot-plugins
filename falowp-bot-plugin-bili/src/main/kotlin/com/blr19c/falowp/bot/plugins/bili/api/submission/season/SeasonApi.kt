@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.season

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.NullNode

/**
 * 创作中心合集和小节管理
 */
class SeasonApi internal constructor(private val request: BiliRequestExecutor) {
    private val path = "/x2/creative/web/season"

    /**
     * 查询本人合集,默认最近修改的排在前面
     */
    suspend fun list(
        page: PageRequest = PageRequest(), order: SeasonOrder = SeasonOrder.MODIFIED, ascending: Boolean = false
    ): PageResult<SeasonEntry> {
        val params = parameters(
            "pn" to page.number, "ps" to page.size, "order" to order.field, "sort" to if (ascending) "asc" else "desc"
        )
        val data = request.read("/x2/creative/web/seasons", params, authenticated = true, service = BiliService.MEMBER)
        val count = data.requiredInt("total")
        val rows = data.path("seasons")
        if (rows.isNull && count == 0) return PageResult(emptyList(), page, 0)
        if (!rows.isArray) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val items = rows.asIterable().map {
            val sections = it.path("sections")
            SeasonEntry(
                decodeResponse(it.path("season")),
                if (sections.isObject) items(sections.path("sections")) else items(sections),
                items(it.path("part_episodes")),
                it.path("seasonStat").takeIf(JsonNode::isObject)?.let { stat -> decodeResponse<SeasonStatistics>(stat) }
            )
        }
        return PageResult(items, page, count.toLong())
    }

    /**
     * 按稿件查询所属合集
     */
    suspend fun findByAid(aid: String): VideoSeason? {
        requireId(aid)
        val data = read("/aid", mapOf("id" to aid))
        val season = if (data.has("season")) data.path("season") else data
        return if (season.isNull || season.isEmpty) null else decodeResponse<VideoSeason>(season)
    }

    /**
     * 创建免费合集,封面使用upload.cover返回的地址
     */
    suspend fun create(title: String, cover: String, description: String = ""): Long {
        require(title.isNotBlank() && cover.isNotBlank())
        val id = request.write(
            "$path/add", parameters("title" to title, "cover" to cover, "desc" to description, "season_price" to 0),
            BiliService.MEMBER
        )
        return id.asString("").toLongOrNull()?.takeIf { it > 0 } ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    }

    /**
     * 修改合集信息,按sections的顺序排列小节
     */
    suspend fun update(entry: SeasonEntry) {
        (val id, val title, val cover, val description, val ended) = entry.season
        require(id > 0 && title.isNotBlank() && cover.isNotBlank() && ended in 0..1)
        require(entry.sections.all { it.seasonId == id })
        val fields = mapOf(
            "id" to id, "title" to title, "cover" to cover,
            "desc" to description, "isEnd" to ended
        )
        write("/edit", mapOf("season" to fields, "sorts" to sorts(entry.sections.map { it.id })))
    }

    suspend fun delete(id: Long) {
        require(id > 0)
        request.write("$path/del", parameters("id" to id), BiliService.MEMBER)
    }

    /**
     * 新增小节,返回服务端分配的小节编号
     */
    suspend fun createSection(seasonId: Long, title: String, type: Int = 1): Long {
        require(seasonId > 0 && title.isNotBlank() && type > 0)
        val result = request.writeJson(
            "$path/section/add", mapOf("seasonId" to seasonId, "title" to title, "type" to type), BiliService.MEMBER
        )
        val id = if (result.isObject) result.path("id") else result
        return id.asLong(0).takeIf { it > 0 } ?: throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    }

    suspend fun deleteSection(id: Long) {
        require(id > 0)
        request.write("$path/section/del", parameters("id" to id), BiliService.MEMBER)
    }

    /**
     * 查询指定小节的全部视频
     */
    suspend fun section(id: Long): SeasonSectionDetail {
        require(id > 0)
        val data = read("/section", parameters("id" to id))
        return SeasonSectionDetail(decodeResponse(data.path("section")), items(data.path("episodes")))
    }

    /**
     * 通过copy修改小节标题或调整单集顺序
     */
    suspend fun updateSection(detail: SeasonSectionDetail) {
        (val id, val seasonId, val title, val type) = detail.section
        require(id > 0 && seasonId > 0 && title.isNotBlank())
        val fields = mapOf("id" to id, "seasonId" to seasonId, "title" to title, "type" to type)
        write("/section/edit", mapOf("section" to fields, "sorts" to sorts(detail.episodes.map { it.id })))
    }

    suspend fun addEpisodes(sectionId: Long, episodes: List<AddEpisode>) {
        require(sectionId > 0 && episodes.isNotEmpty() && episodes.distinctBy { it.cid }.size == episodes.size)
        val items = episodes.map { (val aid, val cid, val title) ->
            mapOf("aid" to aid.toLong(), "cid" to cid.toLong(), "title" to title)
        }
        write("/section/episodes/add", mapOf("section_id" to sectionId, "episode" to items))
    }

    /**
     * 将视频移至指定小节
     */
    suspend fun move(aid: String, title: String, target: SeasonSection) {
        require(target.id > 0 && target.seasonId > 0)
        switch(aid, title, target)
    }

    /**
     * 将视频从合集中移出,保留稿件
     */
    suspend fun remove(aid: String, title: String) = switch(aid, title, null)

    private suspend fun switch(aid: String, title: String, target: SeasonSection?) {
        requireId(aid)
        require(title.isNotBlank())
        //显式发送JSON null,避免全局序列化规则忽略移除操作
        val body = mapOf(
            "aid" to aid.toLong(), "title" to title, "season_id" to (target?.seasonId ?: NullNode.instance),
            "section_id" to (target?.id ?: NullNode.instance)
        )
        request.execute(
            BiliEndpoint(
                "$path/switch", BiliService.MEMBER, BiliMethod.POST, BiliAuthentication.CSRF,
                bodyFormat = BiliBodyFormat.JSON, responseField = null, checkCode = false
            ) {
                if (it.has("code")) it.checkBusinessCode()
                else if (it.requiredText("aid") != aid) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            }, body = body
        )
    }

    private fun sorts(ids: List<Long>): List<Map<String, Number>> {
        require(ids.all { it > 0 } && ids.distinct().size == ids.size)
        return ids.mapIndexed { index, id -> mapOf("id" to id, "sort" to index + 1) }
    }

    private suspend fun read(suffix: String, params: Map<String, String>) =
        request.read(path + suffix, params, authenticated = true, service = BiliService.MEMBER)

    private suspend fun write(suffix: String, body: Map<String, Any>) {
        request.writeJson(path + suffix, body, BiliService.MEMBER)
    }

    private inline fun <reified T : Any> items(data: JsonNode): List<T> =
        if (data.isMissingNode || data.isNull) emptyList() else decodeResponse(data)
}
