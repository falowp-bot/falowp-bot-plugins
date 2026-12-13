package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 投稿或编辑成功后的稿件标识,发布状态以创作中心审核结果为准
 */
data class SubmissionResult(val aid: String, val bvid: String) {
    init {
        require((aid.toLongOrNull() ?: 0) > 0 && bvid.isNotBlank()) { "投稿回执缺少有效的稿件编号" }
    }
}

/**
 * 稿件列表筛选条件
 */
@Suppress("unused")
enum class SubmissionStatus(val value: String) {
    ALL("is_pubing,pubed,not_pubed"), PROCESSING("is_pubing"), PUBLISHED("pubed"), UNPUBLISHED("not_pubed")
}

/**
 * 创作中心的稿件和审核信息,保留平台原始状态码
 */
data class SubmissionArchive(
    val aid: String,
    val bvid: String,
    val title: String,
    val state: Int,
    @field:JsonProperty("state_desc") val stateDescription: String = "",
    @field:JsonProperty("reject_reason") val rejectReason: String = "",
    @field:JsonProperty("desc") val description: String = "",
    val cover: String = "",
    val tid: Int = 0,
    val tag: String = "",
    val copyright: Int = 0,
    val source: String = "",
    val dtime: Long = 0,
    @field:JsonProperty("is_only_self") val onlySelf: Int = 0,
    @field:JsonProperty("state_descv3") val progress: ArchiveProgress? = null,
) {
    /**
     * 转码状态优先使用创作中心的独立标记,旧响应根据稿件状态判断
     */
    val transcoding: TranscodingState
        get() = when (progress?.transcoding) {
            1 -> TranscodingState.PROCESSING
            2 -> TranscodingState.COMPLETED
            3 -> TranscodingState.FAILED
            else -> when (state) {
                -30, -15, -9 -> TranscodingState.PROCESSING
                -16 -> TranscodingState.FAILED
                -50, -40, -13, -10, -8, -7, -6, -1, 0, 1 -> TranscodingState.COMPLETED
                else -> TranscodingState.UNKNOWN
            }
        }
}

enum class TranscodingState { PROCESSING, COMPLETED, FAILED, UNKNOWN }

data class ArchiveProgress(
    @field:JsonProperty("xcode_tag") val transcoding: Int = 0,
    @field:JsonProperty("aegis_tag") val review: Int = 0,
)

/**
 * 投稿状态只标识处理阶段,平台没有提供准确的转码百分比
 */
val SubmissionArchive.processing: Boolean
    get() = transcoding != TranscodingState.FAILED && state in setOf(-30, -15, -13, -10, -9, -8, -7, -6, -1)

/**
 * 稿件详情,分P按创作中心的顺序返回
 */
data class SubmissionDetail(val archive: SubmissionArchive, val videos: List<SubmissionPart>)

/**
 * 投稿分区,新分区没有父级
 */
data class SubmissionCategory(
    val id: Int,
    val name: String,
    val parent: Int? = null,
    @field:JsonProperty("parent_name") val parentName: String? = null,
    val description: String? = null,
)

/**
 * 创作中心话题
 */
data class SubmissionTopic(
    @param:JsonAlias("topic_id") val id: Long,
    @param:JsonAlias("topic_name") val name: String,
    val description: String = "",
    @field:JsonProperty("mission_id") val missionId: Long = 0,
    @field:JsonProperty("activity_text") val activityText: String = "",
    @field:JsonProperty("activity_description") val activityDescription: String = "",
)

/**
 * 话题搜索结果,下一次搜索使用返回的偏移量
 */
data class TopicSearchResult(val topics: List<SubmissionTopic>, val nextOffset: Int?)

/**
 * 标签校验结果
 */
data class TagCheck(val code: Int, val content: String = "") {
    val available: Boolean get() = code == 0
}

/**
 * 分区简介格式,components为创作中心返回的表单描述
 */
data class DescriptionFormat(
    val id: Int,
    @field:JsonProperty("typeid") val tid: Int,
    val copyright: Int,
    val components: String = "",
)

/**
 * 投稿模板,模板编号和视频分区编号相互独立
 */
data class SubmissionTemplate(
    @field:JsonProperty("tid") val id: Long = 0,
    val name: String,
    @field:JsonProperty("typeid") val categoryId: Int,
    val title: String = "",
    val tags: String = "",
    val description: String = "",
    val copyright: Int,
    @field:JsonProperty("is_default") val isDefault: Int = 0,
)

/**
 * UPOS上传线路
 */
data class UploadLine(val os: String, val query: String, @field:JsonProperty("probe_url") val probeUrl: String)

/**
 * 服务端已确认的分片上传进度,partNumber为已完成的分片数
 */
data class UploadProgress(
    val partNumber: Int,
    val parts: Int,
    val uploadedBytes: Long,
    val totalBytes: Long,
    val stage: UploadStage,
) {
    @Suppress("unused")
    val percent: Int
        get() = if (stage == UploadStage.COMPLETED) 100 else minOf(99, (uploadedBytes * 100 / totalBytes).toInt())
}

/**
 * 上传阶段,完成合并后才可用于投稿
 */
enum class UploadStage { PREPARING, UPLOADING, MERGING, COMPLETED }
