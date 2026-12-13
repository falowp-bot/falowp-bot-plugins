package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

/**
 * 已上传的视频分P,filename为UPOS返回的文件标识,不含扩展名
 */
data class SubmissionPart(
    val filename: String,
    val cid: String,
    val title: String,
    @field:JsonProperty("desc") val description: String = "",
    val account: String? = null,
) {
    init {
        require(filename.isNotBlank() && '/' !in filename && '\\' !in filename)
        require(cid.toLongOrNull()?.let { it > 0 && it.toString() == cid } == true) { "分P编号无效" }
    }

    internal fun body(): Map<String, Any> = mapOf(
        "filename" to filename, "cid" to cid.toLong(), "title" to title, "desc" to description
    )
}

/**
 * 联合投稿成员及其分工
 */
data class SubmissionStaff(val mid: Long, val title: String) {
    init {
        require(mid > 0 && title.isNotBlank())
    }
}

/**
 * 视频版权类型
 */
enum class SubmissionCopyright(val value: Int) { ORIGINAL(1), REPOST(2) }

/**
 * 投稿和完整编辑参数,分P顺序与videos一致
 *
 * @param tid 视频子分区,可从分区预测结果中选取
 * @param humanTypeId 创作中心新分区
 * @param source 转载视频的原始来源
 * @param publishAt 定时发布时间,由B站执行,未指定时审核通过后发布
 * @param onlySelf 仅自己可见
 */
data class SubmissionRequest(
    val title: String,
    val tid: Int,
    val tags: List<String>,
    val videos: List<SubmissionPart>,
    val description: String = "",
    val cover: String = "",
    val cover43: String = "",
    val copyright: SubmissionCopyright = SubmissionCopyright.ORIGINAL,
    val source: String = "",
    val humanTypeId: Int? = null,
    val publishAt: Instant? = null,
    val onlySelf: Boolean = false,
    val dynamic: String = "",
    val topicId: Long? = null,
    val missionId: Long? = null,
    val descriptionFormatId: Int = 9999,
    val settings: SubmissionSettings = SubmissionSettings(),
    val richDescription: List<DescriptionSegment> = emptyList(),
    val webDraftId: Long? = null,
    val staff: List<SubmissionStaff> = emptyList(),
) {
    internal fun body(aid: String? = null, draft: Boolean = false): Map<String, Any> = buildMap {
        issues(draft).firstOrNull()?.let { throw IllegalArgumentException(it.reason) }
        aid?.let { put("aid", it.toLong()) }
        if (staff.isNotEmpty()) {
            put("staffs", staff)
            if (aid != null) put("handle_staff", true)
        }
        put("title", title)
        put("tid", tid)
        humanTypeId?.let { put("human_type2", it) }
        put("tag", tags.joinToString(",") { it.trim() })
        put("videos", videos.map { it.body() })
        put("cover", cover)
        put("cover43", cover43)
        put("copyright", copyright.value)
        if (copyright == SubmissionCopyright.REPOST) put("source", source)
        put("desc", displayDescription)
        if (richDescription.isNotEmpty()) put("desc_v2", richDescription.map { it.body() })
        if (!draft) put("desc_format_id", descriptionFormatId)
        put("dynamic", dynamic)
        topicId?.let { put("topic_id", it) }
        missionId?.let { put("mission_id", it) }
        publishAt?.let { put("dtime", it.epochSecond) }
        put("is_only_self", if (onlySelf) 1 else 0)
        putAll(settings.body(copyright))
        if (!draft) put("interactive", 0)
        if (aid == null) webDraftId?.let {
            put(if (draft) "id" else "draft_id", it)
        }
        put("act_reserve_create", 0)
        put("web_os", if (aid == null) 3 else 1)
    }
}

/**
 * 版权、互动和音视频设置
 */
data class SubmissionSettings(
    val allowReprint: Boolean = false,
    val allowRecreation: Boolean = true,
    val closeComments: Boolean = false,
    val selectComments: Boolean = false,
    val closeDanmaku: Boolean = false,
    val dolby: Boolean = false,
    val losslessMusic: Boolean = false,
    val subtitleLanguage: String = "",
    val panorama: Boolean = false,
    val creatorStatement: String? = null,
    val allowSubtitles: Boolean = true,
) {
    init {
        require(!closeComments || !selectComments) { "关闭评论时不能开启精选评论" }
    }

    internal fun body(copyright: SubmissionCopyright): Map<String, Any> = buildMap {
        put("no_reprint", if (allowReprint || copyright == SubmissionCopyright.REPOST) 0 else 1)
        put("recreate", if (allowRecreation) -1 else 1)
        put("subtitle", mapOf("open" to if (allowSubtitles) 0 else 1, "lan" to subtitleLanguage))
        put("up_close_reply", closeComments)
        put("up_selection_reply", selectComments)
        put("up_close_danmu", closeDanmaku)
        put("dolby", if (dolby) 1 else 0)
        put("lossless_music", if (losslessMusic) 1 else 0)
        put("no_disturbance", 0)
        if (panorama) put("is_360", 1)
        creatorStatement?.let { put("neutral_mark", it) }
    }
}

/**
 * 简介片段,指定uid时文本为不带@的用户名
 */
data class DescriptionSegment(val text: String, val uid: String? = null) {
    init {
        require(text.isNotEmpty())
        if (uid != null) {
            require(uid.matches(Regex("[1-9][0-9]*")) && !text.startsWith('@') && text.isNotBlank())
        }
    }

    internal val display get() = if (uid == null) text else "@$text"

    internal fun body() = mapOf("raw_text" to text, "biz_id" to uid.orEmpty(), "type" to if (uid == null) 1 else 2)
}

/**
 * 删除稿件所需的人工验证结果,按创作中心要求提供短信验证码
 */
class DeletionVerification(
    val challenge: String,
    val validate: String,
    val seccode: String,
    val smsCode: String? = null,
    val success: Int = 1,
) {
    init {
        require(success in 0..1)
        require(challenge.isNotBlank() && validate.isNotBlank() && seccode.isNotBlank())
    }
}

internal fun SubmissionRequest.checkAccount(account: String) {
    require(videos.all { it.account == null || it.account == account }) { "稿件包含其他账号上传的分P" }
}
