package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import com.blr19c.falowp.bot.system.json.Json
import com.fasterxml.jackson.annotation.JsonProperty
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.minutes

/**
 * 同一账号和断点只允许一个上传任务写入,暂停时仍续期,进程退出后允许接管
 * 分片和占用期限共用一个版本,旧任务无法覆盖接管后的进度
 */
internal class UploadCheckpoint(
    private val store: SubmissionStore?, private val account: String, private val id: String?, private val title: String
) {
    private val key = id?.let { submissionKey(account, "upload", it) }
    private val mutex = Mutex()
    private var revision: String? = null
    private var session: UploadSession? = null

    suspend fun <T> use(upload: suspend (UploadSession?) -> T): T {
        if (key == null) return upload(null)
        require(!id.isNullOrBlank() && store != null) { "断点续传需要非空标识和投稿存储" }
        val previous = store.load(key)
        val saved = previous?.let { Json.readObj<Snapshot>(it.payload) }
        check(saved == null || !saved.active()) { "上传任务正在进行中" }
        revision = previous?.revision
        session = saved?.session
        var completed = false
        write()
        try {
            return coroutineScope {
                val renewal = launch {
                    while (isActive) {
                        delay(1.minutes)
                        mutex.withLock { write() }
                    }
                }
                try {
                    upload(session).also { completed = true }
                } finally {
                    renewal.cancel()
                }
            }
        } finally {
            withContext(NonCancellable) {
                if (completed || session == null) {
                    check(store.replace(key, revision, null)) { "上传断点已变更" }
                } else write(release = true)
            }
        }
    }

    suspend fun save(current: UploadSession, part: UploadedPart? = null) = mutex.withLock {
        if (part != null) current.parts.add(part)
        if (key != null) {
            session = current
            write()
        }
    }

    private suspend fun write(release: Boolean = false) = withContext(NonCancellable) {
        val expires = if (release) 0 else System.currentTimeMillis() + 5.minutes.inWholeMilliseconds
        val index = SubmissionIndex(
            account, RecordKind.UPLOAD, requireNotNull(id), title, session?.parts?.size ?: 0, session?.chunks ?: 0
        )
        val next = SubmissionRecord(Json.toJsonString(Snapshot(session, expires)), index = index)
        check(requireNotNull(store).replace(requireNotNull(key), revision, next)) { "上传断点已被其他任务修改" }
        revision = next.revision
    }

    private class Snapshot(val session: UploadSession?, val expires: Long) {
        fun active() = expires > System.currentTimeMillis()
    }

    companion object {
        fun active(record: SubmissionRecord): Boolean = Json.readObj<Snapshot>(record.payload).active()
    }
}

internal class UploadedPart(val partNumber: Int, @field:JsonProperty("eTag") val tag: String)

internal class UploadSession(
    val endpoint: String,
    val uri: String,
    val auth: String,
    val cid: String,
    val total: Long,
    val chunkSize: Int,
    val chunks: Int,
    val uploadId: String,
    val hash: String?,
    val threads: Int,
    val parts: MutableList<UploadedPart> = mutableListOf(),
) {
    fun validate() {
        require(chunkSize in 1..64 * 1024 * 1024 && threads in 1..8 && chunks in 1..100_000)
        require((total - 1) / chunkSize + 1 == chunks.toLong()) { "断点分片数量无效" }
        require(parts.all { (val partNumber, val tag) -> partNumber in 1..chunks && tag.isNotBlank() })
        require(parts.distinctBy { it.partNumber }.size == parts.size) { "断点分片重复" }
    }

    fun size(number: Int) = minOf(total - (number - 1L) * chunkSize, chunkSize.toLong()).toInt()
}
