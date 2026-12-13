@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import com.blr19c.falowp.bot.plugins.bili.api.submission.analytics.AnalyticsApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.archive.ArchiveApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.editor.CardApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.editor.SubtitleApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.metadata.SubmissionMetadataApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.season.SeasonApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.template.TemplateApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.upload.UploadApi
import com.blr19c.falowp.bot.plugins.bili.api.submission.upload.UploadControl
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

/**
 * 创作中心视频投稿,prepare只上传并生成可编辑的草稿,submit才会提交审核
 */
class SubmissionApi internal constructor(
    private val request: BiliRequestExecutor, private val store: SubmissionStore?
) {
    val upload = UploadApi(request, store)
    val cards = CardApi(request)
    val subtitle = SubtitleApi(request)
    val archive = ArchiveApi(request)
    val season = SeasonApi(request)
    val analytics = AnalyticsApi(request)
    val metadata = SubmissionMetadataApi(request)
    val template = TemplateApi(request)
    val webDraft = WebDraftApi(request, this, store)
    private val publisher = SubmissionPublisher(request, archive, store)

    /**
     * 选择视频并同时填写稿件信息,未指定的分区和标签从推荐结果补齐
     * resumeKey用于可中断的上传,不作为草稿编号
     */
    suspend fun prepare(
        file: Path, resumeKey: String? = null, control: UploadControl? = null,
        onProgress: suspend (UploadProgress) -> Unit = {},
        configure: suspend SubmissionDraft.() -> Unit = {}
    ): SubmissionDraft {
        val account = request.memberId()
        return request.asMember(account) {
            coroutineScope {
                val title = file.nameWithoutExtension.take(80)
                val first = async {
                    upload.video(file, title, resumeKey = resumeKey, control = control, onProgress = onProgress)
                }
                val draft = SubmissionDraft(this@SubmissionApi, account, title)
                configure(draft)
                val video = first.await()
                draft.videos.add(0, if (draft.videos.isEmpty()) video.copy(title = draft.title) else video)
                draft.suggest()
                draft
            }
        }
    }

    /**
     * 直接上传单个分P,需要选择线路或断点时可使用upload.video
     */
    suspend fun uploadVideo(
        file: Path, title: String = file.nameWithoutExtension, description: String = "",
        line: UploadLine? = null, onProgress: suspend (UploadProgress) -> Unit = {}
    ): SubmissionPart = upload.video(file, title, description, line, onProgress = onProgress)

    suspend fun uploadCover(file: Path): String = upload.cover(file)

    suspend fun uploadCover(bytes: ByteArray): String = upload.cover(bytes)

    suspend fun checkBeforeSubmit(options: SubmissionRequest, online: Boolean = false): List<SubmissionIssue> {
        val issues = options.issues().toMutableList()
        if (!online || issues.isNotEmpty()) return issues
        val account = request.memberId()
        options.checkAccount(account)
        request.asMember(account) {
            suspend fun checkTitle(field: String, content: String, type: Int) {
                try {
                    request.read(
                        "/x/vupre/web/archive/precheck", parameters("content" to content, "check_item" to type),
                        authenticated = true, service = BiliService.MEMBER
                    )
                } catch (ex: BiliApiException) {
                    if (ex.code !in 20000..20999) throw ex
                    issues.add(SubmissionIssue(field, "标题校验未通过", ex.code))
                }
            }
            checkTitle("title", options.title, 1)
            options.videos.forEachIndexed { index, part -> checkTitle("videos[$index].title", part.title, 2) }
            options.tags.forEachIndexed { index, tag ->
                val result = metadata.checkTag(tag)
                if (!result.available) issues.add(SubmissionIssue("tags[$index]", "标签不可用", result.code))
            }
        }
        return issues
    }

    /**
     * 配置投稿存储后按分P去重,结果未知时先调用confirm
     */
    suspend fun submit(options: SubmissionRequest): SubmissionResult = publisher.submit(options)

    /**
     * 使用提交时的快照核对稿件,尚未查到时保留待确认状态
     */
    suspend fun confirm(options: SubmissionRequest): SubmissionResult? = publisher.confirm(options)

    /**
     * 仅在人工确认未投稿且没有进行中的提交后调用,已成功的回执不能清除
     */
    suspend fun clearPending(options: SubmissionRequest) = publisher.clearPending(options)

    /**
     * 创建空白草稿,可先保存标题和标签再上传视频
     */
    suspend fun newDraft(title: String = "") = SubmissionDraft(this, request.memberId(), title)

    /**
     * 从稿件快照创建草稿,更新本地草稿时保留读取时的版本
     */
    internal suspend fun fromRequest(
        options: SubmissionRequest, id: String? = null, revision: String? = null
    ): SubmissionDraft {
        val account = request.memberId()
        options.checkAccount(account)
        return SubmissionDraft(this, account, options.title, options, id, revision)
    }

    /**
     * 按最近修改时间查询当前账号的本地草稿
     */
    suspend fun drafts(page: PageRequest = PageRequest()): PageResult<SubmissionIndex> =
        store.indexed().list(request.memberId(), RecordKind.DRAFT, page)

    /**
     * 按编号加载当前账号的本地草稿
     */
    suspend fun draft(id: String): SubmissionDraft? {
        val account = request.memberId()
        val key = draftKey(account, id)
        val record = requireNotNull(store).load(key) ?: return null
        val options = Json.readObj<SubmissionRequest>(record.payload)
        options.checkAccount(account)
        return SubmissionDraft(this, account, options.title, options, id, record.revision)
    }

    internal suspend fun save(draft: SubmissionDraft, account: String, id: String, options: SubmissionRequest): String {
        options.checkAccount(account)
        val key = draftKey(account, id)
        val count = options.videos.size
        val index = SubmissionIndex(account, RecordKind.DRAFT, id, options.title, count, count)
        val value = SubmissionRecord(Json.toJsonString(options), index = index)
        val revision = if (draft.id == id) draft.revision else null
        check(requireNotNull(store).replace(key, revision, value)) { "草稿已存在或被修改,请重新加载" }
        return value.revision
    }

    suspend fun deleteDraft(id: String) {
        val key = draftKey(request.memberId(), id)
        val current = requireNotNull(store).load(key) ?: return
        check(store.replace(key, current.revision, null)) { "草稿已变更" }
    }

    private fun draftKey(account: String, id: String): String {
        require(store != null && id.isNotBlank()) { "请提供投稿存储和非空草稿编号" }
        return submissionKey(account, "draft", id)
    }

    internal suspend fun <T> withAccount(account: String, action: suspend () -> T): T {
        check(request.memberId() == account) { "投稿账号已切换" }
        return request.asMember(account, action)
    }
}
