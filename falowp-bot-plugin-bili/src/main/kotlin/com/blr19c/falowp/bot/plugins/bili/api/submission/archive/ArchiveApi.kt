@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.archive

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import com.blr19c.falowp.bot.plugins.bili.api.video.VideoId
import com.blr19c.falowp.bot.plugins.bili.api.video.parameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.milliseconds

/**
 * 本人稿件查询和管理
 */
class ArchiveApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 读取原稿再编辑,只有明确修改的属性会被替换
     */
    suspend fun edit(video: VideoId, change: ArchiveEditor.() -> Unit): SubmissionResult {
        val account = request.memberId()
        return request.asMember(account) {
            val data = request.read(
                "/x/vupre/web/archive/view", video.parameters(), authenticated = true, service = BiliService.MEMBER
            )
            val detail = decodeResponse<SubmissionDetail>(data)
            val editor = ArchiveEditor(detail).apply(change)
            require(editor.videos.all { it.account == null || it.account == account }) { "分P与稿件账号不一致" }
            val body = editor.body(data.path("archive"), data.path("videos"))
            decodeResponse<SubmissionResult>(
                request.writeJson("/x/vu/web/edit", body, BiliService.MEMBER, parameters("t" to System.currentTimeMillis()))
            )
        }
    }

    /**
     * 完整编辑已有稿件,需按顺序提供全部保留的分P
     */
    suspend fun replace(aid: String, options: SubmissionRequest): SubmissionResult {
        requireId(aid)
        val account = request.memberId()
        options.checkAccount(account)
        return request.asMember(account) {
            val params = parameters("t" to System.currentTimeMillis())
            decodeResponse<SubmissionResult>(request.writeJson("/x/vu/web/edit", options.body(aid), BiliService.MEMBER, params))
        }
    }

    /**
     * 按AV或BV查询本人稿件详情及分P
     */
    suspend fun detail(video: VideoId): SubmissionDetail = decodeResponse(
        request.read("/x/vupre/web/archive/view", video.parameters(), authenticated = true, service = BiliService.MEMBER)
    )

    /**
     * 分页查询本人稿件、审核状态和驳回原因
     */
    suspend fun list(
        page: PageRequest = PageRequest(),
        status: SubmissionStatus = SubmissionStatus.ALL,
        keyword: String? = null,
        tid: Int? = null,
    ): PageResult<SubmissionArchive> {
        val data = request.read(
            "/x/web/archives", parameters(
                "pn" to page.number, "ps" to page.size, "status" to status.value, "keyword" to keyword,
                "tid" to tid, "coop" to 1, "interactive" to 1, "client_type" to 1
            ), authenticated = true, service = BiliService.MEMBER
        )
        val items = data.path("arc_audits")
        val count = data.path("page").requiredInt("count")
        if (!items.isArray && !(items.isNull && count == 0)) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val archives = items.asIterable().map { decodeResponse<SubmissionArchive>(it.path("Archive")) }
        return PageResult(archives, page, count.toLong())
    }

    /**
     * 定期回查本人稿件,转码中和审核中继续等待,其他状态交给调用方处理
     */
    suspend fun awaitReview(
        video: VideoId, intervalMillis: Long = 30_000, timeoutMillis: Long = 3_600_000,
        onChange: suspend (SubmissionArchive) -> Unit = {}
    ): SubmissionArchive {
        require(intervalMillis >= 1000 && timeoutMillis > 0)
        val account = request.memberId()
        return request.asMember(account) {
            withTimeout(timeoutMillis.milliseconds) {
                var current = detail(video).archive
                onChange(current)
                while (current.processing) {
                    delay(intervalMillis.milliseconds)
                    val next = detail(video).archive
                    if (next != current) onChange(next)
                    current = next
                }
                current
            }
        }
    }

    /**
     * 删除本人稿件,验证结果需由调用方在创作中心完成验证后提供
     */
    suspend fun delete(aid: String, verification: DeletionVerification) {
        requireId(aid)
        request.write(
            "/x/web/archive/delete", parameters(
                "aid" to aid, "geetest_challenge" to verification.challenge, "geetest_validate" to verification.validate,
                "geetest_seccode" to verification.seccode, "success" to verification.success, "sms_code" to verification.smsCode
            ), BiliService.MEMBER
        )
    }
}
