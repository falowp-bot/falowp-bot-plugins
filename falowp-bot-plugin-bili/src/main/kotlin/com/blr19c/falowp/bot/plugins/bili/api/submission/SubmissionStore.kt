package com.blr19c.falowp.bot.plugins.bili.api.submission

import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import java.security.MessageDigest

/**
 * 投稿记录存储,内容可能包含临时上传凭证,不可写入日志
 * replace按版本原子更新,expected为空时只允许新增,value为空时删除
 */
interface SubmissionStore {
    suspend fun load(key: String): SubmissionRecord?
    suspend fun replace(key: String, expected: String?, value: SubmissionRecord?): Boolean
}

/**
 * 投稿记录,每次写入使用独立版本号
 */
class SubmissionRecord(
    val payload: String, val revision: String = java.util.UUID.randomUUID().toString(), val index: SubmissionIndex? = null
)

internal fun submissionKey(account: String, type: String, id: String): String =
    MessageDigest.getInstance("SHA-256").digest("$account:$type:$id".toByteArray()).toHexString()

/**
 * 列表索引与正文同事务写入,查询列表时不读取上传凭证
 */
interface IndexedSubmissionStore : SubmissionStore {
    suspend fun list(account: String, kind: RecordKind, page: PageRequest): PageResult<SubmissionIndex>
}

enum class RecordKind { DRAFT, UPLOAD }

data class SubmissionIndex(
    val account: String, val kind: RecordKind, val id: String, val title: String,
    val completed: Int, val total: Int, val updatedAt: Long = System.currentTimeMillis()
)

internal fun SubmissionStore?.indexed() = requireNotNull(this as? IndexedSubmissionStore) { "需要支持分页的投稿存储" }
