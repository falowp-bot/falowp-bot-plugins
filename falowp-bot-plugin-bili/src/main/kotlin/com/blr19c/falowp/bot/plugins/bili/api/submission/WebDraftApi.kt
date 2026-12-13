@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.time.Instant

/**
 * 网页草稿箱,与本地草稿独立,仅显式保存时写入创作中心
 */
class WebDraftApi internal constructor(
    private val request: BiliRequestExecutor, private val submission: SubmissionApi, private val store: SubmissionStore?
) {
    private val path = "/x/vupre/web/draft"

    suspend fun list(): List<WebDraftInfo> {
        val data = request.read("$path/list", authenticated = true, service = BiliService.MEMBER)
        return if (data.isNull) emptyList() else decodeResponse(data)
    }

    /**
     * 读取网页草稿为可编辑的本地对象,保存到网页或提交时沿用原草稿编号
     */
    suspend fun load(id: Long): SubmissionDraft {
        require(id > 0)
        val account = request.memberId()
        return request.asMember(account) {
            val data = request.read("$path/view", parameters("id" to id), authenticated = true, service = BiliService.MEMBER)
            if (data.has("id") && data.path("id").asLong(0) != id) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            val title = data.path("title").asString("")
            val draft = SubmissionDraft(submission, account, title, webId = id)
            val videos = data.path("videos")
            if (!videos.isArray || videos.size() != 1) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            val part = videos.path(0)
            draft.videos.add(
                SubmissionPart(
                    part.requiredText("filename"), part.requiredText("cid"),
                    part.path("title").asString("").ifBlank { title }, part.path("desc").asString(""), account
                )
            )
            if (data.path("staffs").isArray) draft.staff = decodeResponse(data.path("staffs"))
            draft.tid = data.path("tid").asInt(0)
            draft.humanTypeId = data.path("human_type2").asInt(0).takeIf { it > 0 }
            draft.tags = data.path("tag").asString("").split(',').map(String::trim).filter(String::isNotEmpty)
            draft.description = data.path("desc").asString("")
            draft.richDescription = segments(data.path("desc_v2"))
            draft.cover = data.path("cover").asString("")
            draft.cover43 = data.path("cover43").asString("")
            draft.source = data.path("source").asString("")
            if (data.path("copyright").asInt(1) == 2) draft.copyright = SubmissionCopyright.REPOST
            draft.onlySelf = data.flag("is_only_self")
            draft.dynamic = data.path("dynamic").asString("")
            draft.topicId = data.path("topic_id").asLong(0).takeIf { it > 0 }
            draft.missionId = data.path("mission_id").asLong(0).takeIf { it > 0 }
            draft.publishAt = data.path("dtime").asLong(0).takeIf { it > 0 }?.let(Instant::ofEpochSecond)
            draft.settings = SubmissionSettings(
                allowReprint = data.path("no_reprint").asInt(1) == 0,
                allowRecreation = data.path("recreate").asInt(-1) != 1,
                closeComments = data.flag("up_close_reply"), selectComments = data.flag("up_selection_reply"),
                closeDanmaku = data.flag("up_close_danmu"), dolby = data.flag("dolby"),
                losslessMusic = data.flag("lossless_music"), panorama = data.flag("is_360"),
                allowSubtitles = data.path("subtitle").path("open").asInt(0) == 0,
                subtitleLanguage = data.path("subtitle").path("lan").asString(""),
                creatorStatement = data.path("neutral_mark").asString("").ifBlank { null }
            )
            draft
        }
    }

    /**
     * 新增或更新单P草稿,多P稿件使用SubmissionDraft.save保存在本地
     */
    internal suspend fun save(options: SubmissionRequest, retry: Boolean): Long? {
        require(options.videos.size == 1) { "网页草稿只支持已上传的单P稿件" }
        val body = options.body(draft = true)
        options.webDraftId?.let {
            request.writeJson("$path/update", body, BiliService.MEMBER)
            return it
        }

        //先记录新增意图,取消、超时或进程重启后只回查,不重发新增请求
        val cid = options.videos.single().cid
        if (store == null && retry) return find(cid, options.title)
        val key = submissionKey(request.memberId(), "web-draft", cid)
        val pending = SubmissionRecord(submissionKey("web-draft", "content", Json.toJsonString(body)))
        if (store != null) {
            val previous = store.load(key)
            if (previous != null) {
                check(previous.payload == pending.payload) { "该分P已保存过其他内容,请先核对网页草稿箱" }
                return find(cid, options.title)
            }
            check(store.replace(key, null, pending)) { "该分P正在保存,请稍后核对网页草稿箱" }
        }
        val result = try {
            request.writeJson("$path/add", body, BiliService.MEMBER)
        } catch (ex: BiliApiException) {
            if (!ex.uncertain && store != null) {
                check(store.replace(key, pending.revision, null)) { "网页草稿记录已变更" }
            }
            throw ex
        }
        val value = if (result.isObject) result.path("id") else result
        if (value.isIntegralNumber || value.isString) value.asLong(0).takeIf { it > 0 }?.let { return it }
        //新增已成功,回查失败时不能将其当成新增失败再次提交
        return try {
            find(cid, options.title)
        } catch (_: BiliApiException) {
            null
        }
    }

    private suspend fun find(cid: String, title: String): Long? {
        (val id, val name = title) = list().singleOrNull { it.cid == cid } ?: return null
        return id.takeIf { it > 0 && name == title }
    }

    /**
     * 确认没有正在保存的请求且网页草稿已删除或从未创建时,允许重新保存该分P
     */
    suspend fun clearPending(cid: String) {
        requireId(cid)
        val account = request.memberId()
        val key = submissionKey(account, "web-draft", cid)
        val current = requireNotNull(store).load(key) ?: return
        val drafts = request.asMember(account) { list() }
        check(drafts.none { it.cid == cid || it.cid.isNullOrBlank() }) { "无法排除已有网页草稿,请先核对草稿箱" }
        check(store.replace(key, current.revision, null)) { "网页草稿记录已变更" }
    }

    /**
     * 删除网页草稿,不影响本地记录
     */
    suspend fun delete(id: Long) {
        require(id > 0)
        request.write("$path/delete", parameters("id" to id), BiliService.MEMBER)
    }

    private fun JsonNode.flag(key: String): Boolean {
        val value = path(key)
        return if (value.isBoolean) value.asBoolean() else value.asInt(0) == 1
    }

    private fun segments(data: JsonNode): List<DescriptionSegment> {
        if (!data.isArray) return emptyList()
        return data.asIterable().mapNotNull {
            val text = it.path("raw_text").asString("").ifEmpty { return@mapNotNull null }
            if (it.path("type").asInt(1) == 2) DescriptionSegment(text.removePrefix("@"), it.requiredText("biz_id"))
            else DescriptionSegment(text)
        }
    }
}

/**
 * 网页草稿箱列表项
 */
data class WebDraftInfo(
    val id: Long,
    val title: String = "",
    val cover: String = "",
    val cid: String? = null,
    val duration: Long? = null,
    val mtime: String? = null,
    val validate: Boolean? = null,
)
