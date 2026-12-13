@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.metadata

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import tools.jackson.databind.JsonNode

/**
 * 创作中心投稿辅助接口
 */
class SubmissionMetadataApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 获取新分区列表,对应投稿的humanTypeId
     */
    suspend fun categories(): List<SubmissionCategory> =
        decodeResponse(read("/archive/human/type2/list").path("type_list"))

    /**
     * 根据标题和已上传的文件标识预测子分区,对应投稿的tid
     */
    suspend fun predictCategories(title: String, filename: String = ""): List<SubmissionCategory> {
        require(title.isNotBlank() || filename.isNotBlank())
        return request.execute(
            BiliEndpoint(
                "/x/vupre/web/archive/types/predict", BiliService.MEMBER, BiliMethod.POST, BiliAuthentication.CSRF,
                bodyFormat = BiliBodyFormat.MULTIPART, decode = { decodeResponse<List<SubmissionCategory>>(it) }
            ), parameters("ts" to System.currentTimeMillis()), form = parameters("title" to title, "filename" to filename)
        )
    }

    /**
     * 根据视频信息获取推荐标签
     */
    suspend fun recommendTags(
        title: String, tid: Int? = null, filename: String? = null, description: String? = null, cover: String? = null
    ): List<String> {
        val data = read(
            "/tag/recommend", parameters(
                "title" to title, "subtype_id" to tid, "filename" to filename, "description" to description,
                "cover_url" to cover?.removePrefix("https:")?.removePrefix("http:")
            )
        )
        if (!data.isArray) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return data.asIterable().map { it.requiredText("tag") }
    }

    /**
     * 检查单个标签是否可用
     */
    suspend fun checkTag(tag: String): TagCheck {
        require(tag.isNotBlank() && ',' !in tag)
        return decodeResponse(read("/topic/tag/check", mapOf("tag" to tag)))
    }

    /**
     * 查询分区对应的简介格式
     */
    suspend fun descriptionFormat(tid: Int, copyright: SubmissionCopyright): DescriptionFormat? {
        require(tid > 0)
        val data = read("/archive/desc/format", parameters("typeid" to tid, "copyright" to copyright.value))
        return if (data.isNull) null else decodeResponse<DescriptionFormat>(data)
    }

    /**
     * 查询推荐话题,对外页码从1开始
     */
    suspend fun topics(
        page: PageRequest = PageRequest(), tid: Int? = null, title: String? = null
    ): List<SubmissionTopic> {
        val data = read(
            "/topic/type", parameters("pn" to page.number - 1, "ps" to page.size, "type_id" to tid, "title" to title)
        )
        return topicList(if (data.isArray) data else data.path("topics"))
    }

    /**
     * 按偏移量搜索话题
     */
    suspend fun searchTopics(keyword: String, offset: Int = 0, size: Int = 20): TopicSearchResult {
        require(offset >= 0 && size in 1..100)
        val result = read(
            "/topic/search", parameters("keywords" to keyword, "offset" to offset, "page_size" to size)
        ).path("result")
        val page = result.path("page_info")
        val more = page.path("has_more")
        if (!more.isBoolean) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val next = if (more.asBoolean()) page.requiredInt("offset") else null
        return TopicSearchResult(topicList(result.path("topics")), next)
    }

    private fun topicList(data: JsonNode): List<SubmissionTopic> =
        if (data.isNull) emptyList() else decodeResponse(data)

    private suspend fun read(path: String, params: Map<String, String> = emptyMap()): JsonNode =
        request.read("/x/vupre/web$path", params, authenticated = true, service = BiliService.MEMBER)
}
