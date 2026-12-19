package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.BiliClient
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension

/**
 * 创作中心统一使用插件登录账号,草稿、投稿和编辑为不同操作
 */
internal fun BiliCapabilities.submission(api: SubmissionApi) {
    val drafts = DraftOperations(api)
    account("submission.check", "投稿预检", api::checkBeforeSubmit)
    write("submission.submit", "提交视频审核", api::submit, "正式投稿，结果未知时使用原稿件参数调用 bili.submission.confirm 核对")
    account("submission.confirm", "核对投稿回执", api::confirm)
    account("submission.drafts", "本地草稿列表", api::drafts)
    account("submission.draft", "读取本地草稿", drafts::load)
    write("submission.saveDraft", "保存本地草稿", drafts::save, "更新时需提供读取到的 revision")
    write("submission.deleteDraft", "删除本地草稿", api::deleteDraft)

    account("submission.webDraft.list", "网页草稿列表", api.webDraft::list)
    account("submission.webDraft.load", "读取网页草稿", drafts::web)
    write("submission.webDraft.save", "保存单P网页草稿", drafts::saveWeb)
    write("submission.webDraft.delete", "删除网页草稿", api.webDraft::delete)
    account("submission.upload.tasks", "断点上传进度", api.upload::tasks)
    account("submission.upload.lines", "可用投稿线路", api.upload::lines)
    account("submission.upload.probe", "探测投稿线路", api.upload::probe)
    write("submission.upload.cover", "上传稿件封面", drafts::cover, "传入标准 Base64 编码的 JPEG 或 PNG")
    write("submission.upload.discard", "放弃本地上传断点", api.upload::discard)

    val archive = api.archive
    account("submission.archive.list", "查询本人稿件和审核状态", archive::list)
    account("submission.archive.detail", "查询稿件详情和分P", archive::detail)
    write("submission.archive.replace", "完整编辑已有稿件", archive::replace, "按顺序提供所有需要保留的分P")

    val metadata = api.metadata
    account("submission.metadata.categories", "投稿分区", metadata::categories)
    account("submission.metadata.predictCategories", "预测投稿分区", metadata::predictCategories)
    account("submission.metadata.recommendTags", "推荐稿件标签", metadata::recommendTags)
    account("submission.metadata.checkTag", "校验投稿标签", metadata::checkTag)
    account("submission.metadata.descriptionFormat", "分区简介格式", metadata::descriptionFormat)
    account("submission.metadata.topics", "投稿话题列表", metadata::topics)
    account("submission.metadata.searchTopics", "搜索投稿话题", metadata::searchTopics)

    val template = api.template
    account("submission.template.list", "投稿模板列表", template::list)
    write("submission.template.create", "创建投稿模板", template::create)
    write("submission.template.update", "更新投稿模板", template::update)
    write("submission.template.delete", "删除投稿模板", template::delete)

    val cards = api.cards
    account("submission.cards.list", "查看视频章节和高能看点", cards::list)
    write("submission.cards.replace", "替换视频章节或高能看点", cards::replace)
    write("submission.cards.clear", "清空视频章节或高能看点", cards::clear)
    account("submission.subtitle.list", "创作中心字幕列表", api.subtitle::list)
    write("submission.subtitle.save", "保存字幕", api.subtitle::save, "默认保存草稿，submit 为 true 时提交审核")
    write("submission.subtitle.delete", "删除字幕", api.subtitle::delete)

    val season = api.season
    account("submission.season.list", "视频合集列表", season::list)
    account("submission.season.findByAid", "查询稿件所属合集", season::findByAid)
    account("submission.season.section", "查询合集小节", season::section)
    write("submission.season.create", "创建视频合集", season::create)
    write("submission.season.update", "更新视频合集", season::update)
    write("submission.season.delete", "删除视频合集", season::delete)
    write("submission.season.createSection", "创建合集小节", season::createSection)
    write("submission.season.updateSection", "更新合集小节", season::updateSection)
    write("submission.season.deleteSection", "删除合集小节", season::deleteSection)
    write("submission.season.addEpisodes", "将稿件加入小节", season::addEpisodes)
    write("submission.season.move", "移动合集稿件", season::move)
    write("submission.season.remove", "从合集移除稿件", season::remove)

    val analytics = api.analytics
    account("submission.analytics.overview", "创作数据概览", analytics::overview)
    account("submission.analytics.compare", "对比近期稿件", analytics::compare)
    account("submission.analytics.trend", "创作数据趋势", analytics::trend)
    account("submission.analytics.survey", "稿件增量与分区排名", analytics::survey)
    account("submission.analytics.sources", "播放来源与设备", analytics::sources)
    account("submission.analytics.audience", "观众分布", analytics::audience)
}

internal data class DraftSnapshot(val revision: String, val options: SubmissionRequest)

internal class DraftOperations(private val api: SubmissionApi) {
    suspend fun load(id: String): DraftSnapshot? = api.draft(id)?.let {
        DraftSnapshot(requireNotNull(it.revision), it.snapshot())
    }

    suspend fun save(id: String, options: SubmissionRequest, revision: String? = null): String {
        val draft = api.fromRequest(options, id, revision)
        draft.save()
        return requireNotNull(draft.revision)
    }

    suspend fun web(id: Long) = api.webDraft.load(id).snapshot()
    suspend fun saveWeb(options: SubmissionRequest) = api.fromRequest(options).saveToWeb()
    suspend fun cover(base64: String) = api.upload.cover(imageBytes(base64, 10 * 1024 * 1024))
}

/**
 * 素材目录由部署方指定,只接受目录内的普通视频文件名
 */
internal fun BiliCapabilities.uploads(client: BiliClient, directory: String) {
    val files = VideoFiles(client.submission, Path.of(directory))
    write("submission.upload.video", "上传单个视频分P", files::video, "仅上传素材，不提交稿件。提供 resumeKey 可断点续传")
}

internal class VideoFiles(private val api: SubmissionApi, private val directory: Path) {
    suspend fun video(filename: String, title: String? = null, description: String = "", resumeKey: String? = null): SubmissionPart {
        val file = withContext(Dispatchers.IO) {
            require(filename.isNotBlank() && filename.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() })
            require(filename.substringAfterLast('.', "").lowercase() in setOf("mp4", "mov", "flv", "mkv", "avi", "webm", "m4v"))
            val root = directory.toRealPath()
            val path = root.resolve(filename)
            require(path.parent == root && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { "投稿素材无效" }
            path
        }
        return api.upload.video(file, title ?: file.nameWithoutExtension, description, resumeKey = resumeKey)
    }
}
