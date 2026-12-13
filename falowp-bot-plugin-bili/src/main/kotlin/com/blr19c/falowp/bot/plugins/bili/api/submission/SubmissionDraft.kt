@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.submission.upload.UploadControl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.nameWithoutExtension

/**
 * 可编辑的本地稿件,不启动后台任务,分P顺序以videos为准
 */
class SubmissionDraft internal constructor(
    private val api: SubmissionApi,
    private val account: String,
    var title: String,
    options: SubmissionRequest? = null,
    internal var id: String? = null,
    internal var revision: String? = null,
    webId: Long? = options?.webDraftId,
) {
    /**
     * 推荐服务不可用时保留已上传素材,可以手动填写或重新调用suggest
     */
    var suggestionError: BiliApiException? = null
        private set

    private val localSave = Mutex()
    private val webSave = Mutex()
    private var awaitingWebId = false
    var webDraftId = webId
        private set

    val videos = options?.videos.orEmpty().toMutableList()
    var staff = options?.staff.orEmpty()
    var tid = options?.tid ?: 0
    var tags = options?.tags.orEmpty()

    /**
     * 修改纯文本时移除原有的@标记,设置富文本时同步展示的简介
     */
    var description: String
        get() = plainDescription
        set(value) {
            if (plainDescription != value) richDescription = emptyList()
            plainDescription = value
        }
    var richDescription = options?.richDescription.orEmpty()
        set(value) {
            if (value.isNotEmpty()) plainDescription = value.joinToString("") { it.display }
            field = value
        }
    private var plainDescription = richDescription.joinToString("") { it.display }
        .ifEmpty { options?.description.orEmpty() }

    var cover = options?.cover.orEmpty()
    var cover43 = options?.cover43.orEmpty()
    var copyright = options?.copyright ?: SubmissionCopyright.ORIGINAL
    var source = options?.source.orEmpty()
    var humanTypeId = options?.humanTypeId
    var publishAt: Instant? = options?.publishAt
    var onlySelf = options?.onlySelf ?: false
    var dynamic = options?.dynamic.orEmpty()
    var topicId = options?.topicId
    var missionId = options?.missionId
    var descriptionFormatId = options?.descriptionFormatId ?: 9999
    var settings = options?.settings ?: SubmissionSettings()

    /**
     * 添加分P,首个视频始终排在配置期间追加的视频之前
     */
    suspend fun addVideo(
        file: Path, title: String = file.nameWithoutExtension, resumeKey: String? = null,
        control: UploadControl? = null, onProgress: suspend (UploadProgress) -> Unit = {}
    ) {
        videos.add(api.withAccount(account) {
            api.upload.video(file, title, resumeKey = resumeKey, control = control, onProgress = onProgress)
        })
    }

    suspend fun cover(file: Path) {
        cover = api.withAccount(account) { api.upload.cover(file) }
    }

    suspend fun coverFromVideo(file: Path, seconds: Double = 0.0, executable: String = "ffmpeg") {
        cover = api.withAccount(account) { api.upload.coverFromVideo(file, seconds, executable) }
    }

    fun tags(vararg values: String) {
        tags = values.map(String::trim).filter(String::isNotEmpty).distinct()
    }

    fun topic(value: SubmissionTopic) {
        topicId = value.id
        missionId = value.missionId.takeIf { it > 0 }
    }

    fun template(value: SubmissionTemplate) {
        if (value.title.isNotBlank()) title = value.title
        tid = value.categoryId
        tags = value.tags.split(',').map(String::trim).filter(String::isNotEmpty).distinct()
        description = value.description
        richDescription = emptyList()
        copyright = SubmissionCopyright.entries.first { it.value == value.copyright }
    }

    /**
     * 手动设置的分区和标签优先
     */
    suspend fun suggest() = api.withAccount(account) {
        suggestionError = null
        val filename = videos.firstOrNull()?.filename.orEmpty()
        try {
            if (tid == 0) tid = api.metadata.predictCategories(title, filename).firstOrNull()?.id ?: 0
            if (tags.isEmpty()) {
                tags = api.metadata.recommendTags(title, tid.takeIf { it > 0 }, filename, description, cover)
                    .filter { it.isNotBlank() && ',' !in it }.distinct().take(10)
            }
        } catch (ex: BiliApiException) {
            suggestionError = ex
        }
    }

    /**
     * 保存当前进度,可在补全必填项前调用
     */
    suspend fun save(id: String = requireNotNull(this.id) { "首次保存需要草稿编号" }) = localSave.withLock {
        revision = api.withAccount(account) { api.save(this, account, id, snapshot()) }
        this.id = id
    }

    /**
     * 保存或更新网页单P草稿,接口没有返回编号时可通过webDraft.list查询
     */
    suspend fun saveToWeb(): Long? = webSave.withLock {
        val options = snapshot()
        options.checkAccount(account)
        try {
            webDraftId = api.withAccount(account) { api.webDraft.save(options, awaitingWebId) }
            awaitingWebId = webDraftId == null
            webDraftId
        } catch (ex: BiliApiException) {
            if (ex.uncertain && webDraftId == null) awaitingWebId = true
            throw ex
        } catch (ex: CancellationException) {
            if (webDraftId == null) awaitingWebId = true
            throw ex
        }
    }

    /**
     * 本地检查不会上传素材,可选用网页校验进一步检查标题、分P标题及标签
     */
    suspend fun checkBeforeSubmit(online: Boolean = false): List<SubmissionIssue> =
        api.withAccount(account) { api.checkBeforeSubmit(snapshot(), online) }

    /**
     * 校验并生成当前稿件快照,不发起请求
     */
    fun preview(): SubmissionRequest = snapshot().also {
        it.checkAccount(account)
        it.body()
    }

    suspend fun submit(): SubmissionResult = api.withAccount(account) { api.submit(preview()) }

    internal fun snapshot() = SubmissionRequest(
        title = title, tid = tid, tags = tags.toList(), videos = videos.toList(), description = description,
        cover = cover, cover43 = cover43, copyright = copyright, source = source, humanTypeId = humanTypeId,
        publishAt = publishAt, onlySelf = onlySelf, dynamic = dynamic, topicId = topicId, missionId = missionId,
        descriptionFormatId = descriptionFormatId, settings = settings, richDescription = richDescription.toList(),
        webDraftId = webDraftId, staff = staff.toList()
    )
}
