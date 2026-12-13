package com.blr19c.falowp.bot.plugins.bili.api.submission

import java.time.Instant

/**
 * 稿件字段问题,本地检查没有平台错误码
 */
data class SubmissionIssue(val field: String, val reason: String, val code: Int? = null)

internal val SubmissionRequest.displayDescription: String
    get() = if (richDescription.isEmpty()) description else richDescription.joinToString("") { it.display }

/**
 * 投稿预检和实际提交共用校验规则,保存网页草稿时允许部分字段暂时留空
 */
internal fun SubmissionRequest.issues(draft: Boolean = false): List<SubmissionIssue> = buildList {
    fun validate(valid: Boolean, field: String, reason: String) {
        if (!valid) add(SubmissionIssue(field, reason))
    }

    validate((draft || title.isNotBlank()) && title.length <= 80, "title", "标题不能为空且不能超过80字")
    val text = displayDescription
    validate(description.isEmpty() || description == text, "description", "纯文本和富文本简介不一致")
    validate(text.length <= 2000, "description", "简介不能超过2000字")
    validate(tid > 0 || draft && tid == 0, "tid", "请选择分区")
    validate(humanTypeId == null || humanTypeId > 0, "humanTypeId", "新分区编号无效")
    validate(descriptionFormatId > 0, "descriptionFormatId", "简介格式编号无效")
    validate(topicId == null || topicId > 0, "topicId", "话题编号无效")
    validate(missionId == null || missionId >= 0, "missionId", "活动编号无效")
    validate(webDraftId == null || webDraftId > 0, "webDraftId", "网页草稿编号无效")
    validate(
        (draft && tags.isEmpty() || tags.size in 1..10) && tags.all { it.isNotBlank() && ',' !in it },
        "tags", "请提供1到10个独立标签"
    )
    validate(videos.isNotEmpty() && videos.distinctBy { it.cid }.size == videos.size, "videos", "分P不能为空或重复")
    videos.forEachIndexed { index, part ->
        validate((draft || part.title.isNotBlank()) && part.title.length <= 80, "videos[$index].title", "分P标题无效")
    }
    validate(draft || copyright != SubmissionCopyright.REPOST || source.isNotBlank(), "source", "转载稿件必须注明来源")
    validate(staff.distinctBy { it.mid }.size == staff.size, "staff", "联合投稿成员重复")
    publishAt?.let { validate(it.epochSecond > Instant.now().epochSecond, "publishAt", "定时发布时间必须晚于当前时间") }
}
