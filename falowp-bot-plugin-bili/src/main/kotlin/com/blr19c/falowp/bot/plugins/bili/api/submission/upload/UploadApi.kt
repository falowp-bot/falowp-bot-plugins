@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Base64
import kotlin.io.path.nameWithoutExtension

/**
 * 视频素材上传,指定resumeKey时保存断点,取消协程后使用相同标识和文件继续上传
 */
class UploadApi internal constructor(
    private val request: BiliRequestExecutor, private val store: SubmissionStore?
) {
    private val uploader = UposUploader(request, store)
    private val coverLimit = 10 * 1024 * 1024

    /**
     * 获取可选的UPOS上传线路
     */
    suspend fun lines(): List<UploadLine> = uploader.lines()

    /**
     * 按实测响应延迟排列可用上传线路,不发送视频内容
     */
    suspend fun probe(): List<UploadLatency> = uploader.probe()

    /**
     * 上传单个分P,默认由B站分配线路,每个分片确认后通知进度
     * 合并前的回调异常会中断上传,完成通知异常不影响已上传的分P
     */
    suspend fun video(
        file: Path,
        title: String = file.nameWithoutExtension,
        description: String = "",
        line: UploadLine? = null,
        resumeKey: String? = null,
        control: UploadControl? = null,
        onProgress: suspend (UploadProgress) -> Unit = {}
    ): SubmissionPart = uploader.upload(file, title, description, line, resumeKey, control, onProgress)

    /**
     * 查询账号下仍有断点的上传任务,进度按已确认分片数统计
     */
    suspend fun tasks(page: PageRequest = PageRequest()): PageResult<SubmissionIndex> =
        store.indexed().list(request.memberId(), RecordKind.UPLOAD, page)

    /**
     * 仅清理指定时间前的闲置断点,跳过上传和暂停中的任务
     */
    suspend fun clearExpired(before: Instant): Int {
        require(before.isBefore(Instant.now()))
        val account = request.memberId()
        val indexed = store.indexed()
        var count = 0
        var page = 1
        do {
            val entries = indexed.list(account, RecordKind.UPLOAD, PageRequest(page, 100))
            var removed = 0
            for (entry in entries.items) {
                if (entry.updatedAt >= before.toEpochMilli()) continue
                val key = submissionKey(account, "upload", entry.id)
                val record = indexed.load(key) ?: continue
                if (record.index != entry || UploadCheckpoint.active(record)) continue
                if (indexed.replace(key, record.revision, null)) removed++
            }
            count += removed
            if (removed == 0) page++
        } while (entries.hasMore == true && entries.items.isNotEmpty())
        return count
    }

    /**
     * 使用本机FFmpeg截取指定时间的画面并上传封面
     */
    suspend fun coverFromVideo(file: Path, seconds: Double = 0.0, executable: String = "ffmpeg"): String =
        cover(extractFrame(file, seconds, executable))

    /**
     * 放弃未完成的本地断点,使用新线路重传前调用
     */
    suspend fun discard(resumeKey: String) {
        require(resumeKey.isNotBlank() && store != null) { "断点续传需要非空标识和投稿存储" }
        val key = submissionKey(request.memberId(), "upload", resumeKey)
        val record = store.load(key) ?: return
        check(!UploadCheckpoint.active(record)) { "上传任务正在进行中" }
        check(store.replace(key, record.revision, null)) { "上传进度已变更" }
    }

    /**
     * 上传JPEG或PNG封面,返回可用于投稿的地址
     */
    suspend fun cover(file: Path): String {
        val bytes = withContext(Dispatchers.IO) {
            require(Files.isRegularFile(file)) { "封面文件无效" }
            Files.newInputStream(file).use { it.readNBytes(coverLimit + 1) }
        }
        return cover(bytes)
    }

    /**
     * 上传内存中的封面图片
     */
    suspend fun cover(bytes: ByteArray): String {
        require(bytes.size in 8..coverLimit) { "封面文件无效或超过10MB" }
        val type = when {
            bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte() -> "jpeg"
            bytes.copyOf(8).contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)) -> "png"
            else -> throw IllegalArgumentException("封面仅支持JPEG或PNG")
        }
        val cover = "data:image/$type;base64,${Base64.getEncoder().encodeToString(bytes)}"
        return request.write("/x/vu/web/cover/up", mapOf("cover" to cover), BiliService.MEMBER).requiredText("url")
    }
}

/**
 * 上传节点探测延迟,单位为毫秒
 */
data class UploadLatency(val line: UploadLine, val millis: Long)
