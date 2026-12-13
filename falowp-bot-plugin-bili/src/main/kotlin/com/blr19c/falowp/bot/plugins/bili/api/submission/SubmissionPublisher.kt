package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.submission.archive.ArchiveApi
import com.blr19c.falowp.bot.plugins.bili.api.video.VideoId
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 以账号和分P定位投稿,按提交时的完整内容核对回执
 */
internal class SubmissionPublisher(
    private val request: BiliRequestExecutor, private val archive: ArchiveApi, private val store: SubmissionStore?
) {
    /**
     * 按账号和分P标识记录回执,不自动重发结果未知的投稿
     */
    suspend fun submit(options: SubmissionRequest): SubmissionResult {
        val account = request.memberId()
        options.checkAccount(account)
        val key = receiptKey(account, options)
        val previous = store?.load(key)
        if (previous != null) {
            return previous.receipt(options).result ?: throw SubmissionPendingException()
        }
        val body = options.body()
        val receipt = SubmissionReceipt(fingerprint(options))
        val pending = SubmissionRecord(Json.toJsonString(receipt))
        if (store != null && !store.replace(key, null, pending)) throw SubmissionPendingException()
        val result = try {
            request.asMember(account) {
                decodeResponse<SubmissionResult>(
                    request.writeJson(
                        "/x/vu/web/add/v3", body, BiliService.MEMBER, parameters("ts" to System.currentTimeMillis())
                    )
                )
            }
        } catch (ex: BiliApiException) {
            if (ex.uncertain) throw SubmissionPendingException(ex)
            if (store != null && !store.replace(key, pending.revision, null)) throw SubmissionPendingException(ex)
            throw ex
        }
        withContext(NonCancellable) { complete(key, pending, receipt, result) }
        return result
    }

    /**
     * 超时后按分P编号核对最近的同名投稿,未找到时保留待确认状态
     */
    suspend fun confirm(options: SubmissionRequest): SubmissionResult? {
        val account = request.memberId()
        options.checkAccount(account)
        val key = receiptKey(account, options)
        val pending = store?.load(key)
        val receipt = pending?.receipt(options)
        receipt?.result?.let { return it }
        return request.asMember(account) {
            val result = findSubmission(options) ?: return@asMember null
            if (pending != null) complete(key, pending, requireNotNull(receipt), result)
            result
        }
    }

    private suspend fun findSubmission(options: SubmissionRequest): SubmissionResult? {
        val ids = options.videos.map { it.cid }
        var number = 1
        do {
            val page = archive.list(PageRequest(number++), keyword = options.title)
            for ((val aid, val bvid, val title) in page.items) {
                if (title != options.title) continue
                val parts = archive.detail(VideoId.Av(aid)).videos
                if (parts.map { it.cid } == ids) return SubmissionResult(aid, bvid)
            }
        } while (page.hasMore == true && page.items.isNotEmpty())
        return null
    }

    /**
     * 仅在人工确认未投稿且没有进行中的提交后调用,已成功的回执不能清除
     */
    suspend fun clearPending(options: SubmissionRequest) {
        val account = request.memberId()
        options.checkAccount(account)
        val key = receiptKey(account, options)
        val pending = store?.load(key) ?: return
        check(pending.receipt(options).result == null) { "稿件已提交" }
        check(store.replace(key, pending.revision, null)) { "投稿状态已变更" }
    }

    private fun SubmissionRecord.receipt(options: SubmissionRequest): SubmissionReceipt {
        val receipt = Json.readObj<SubmissionReceipt>(payload)
        check(receipt.fingerprint == fingerprint(options)) { "稿件内容已变更,请使用原投稿快照核对回执" }
        return receipt
    }

    /**
     * 提交和回查可能同时拿到结果,只接受同一份回执
     */
    private suspend fun complete(
        key: String, pending: SubmissionRecord, receipt: SubmissionReceipt, result: SubmissionResult
    ) {
        if (store == null) return
        val completed = receipt.completed(result)
        if (!store.replace(key, pending.revision, completed)) {
            check(store.load(key)?.payload == completed.payload) { "投稿${result.bvid}已受理,本地回执已变更,请核对稿件" }
        }
    }

    private fun receiptKey(account: String, options: SubmissionRequest): String =
        submissionKey(account, "receipt", options.videos.map { it.cid }.sorted().joinToString(","))

    private fun fingerprint(options: SubmissionRequest) =
        submissionKey("submission", "content", Json.toJsonString(options))

    private class SubmissionReceipt(val fingerprint: String, val result: SubmissionResult? = null) {
        fun completed(result: SubmissionResult) =
            SubmissionRecord(Json.toJsonString(SubmissionReceipt(fingerprint, result)))
    }
}

/**
 * 服务器可能已经受理,请先通过confirm核对稿件
 */
class SubmissionPendingException(cause: BiliApiException? = null) :
    RuntimeException("投稿结果待确认,请先核对创作中心稿件", cause)
