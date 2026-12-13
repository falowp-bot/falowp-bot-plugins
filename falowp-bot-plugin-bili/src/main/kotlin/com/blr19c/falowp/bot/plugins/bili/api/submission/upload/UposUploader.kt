package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tools.jackson.databind.JsonNode
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

/**
 * 上传阶段及接口错误,不携带上传凭证
 */
class UploadException(val stage: UploadStage, val error: BiliApiException) : RuntimeException(error) {
    override val message: String
        get() = "视频上传失败:$stage ${error.kind}"
}

/**
 * UPOS分片上传,按分片编号合并,断点仅在同一账号和相同文件内容下复用
 */
internal class UposUploader(private val request: BiliRequestExecutor, private val store: SubmissionStore?) {
    private val profile = "ugcfx/bup"
    private val trustedHost = Regex("upos-[a-zA-Z0-9-]+\\.bilivideo\\.com")
    private val http = request.http

    suspend fun lines(): List<UploadLine> {
        val data = preupload(mapOf("r" to "probe"), BiliAuthentication.OPTIONAL)
        return decodeResponse<List<UploadLine>>(data.path("lines")).filter { it.os == "upos" }
    }

    /**
     * 只探测受信任的UPOS节点,探测失败的线路不参与重选
     */
    suspend fun probe(): List<UploadLatency> = coroutineScope {
        lines().distinctBy { it.probeUrl }.take(12).mapNotNull { line ->
            val address = line.probeUrl.removePrefix("https:").removePrefix("//")
            val host = address.substringBefore('/')
            if (!trustedHost.matches(host) || address != "$host/OK") return@mapNotNull null
            async {
                try {
                    UploadLatency(line, http.probe(Url("https://$address")))
                } catch (_: BiliApiException) {
                    null
                }
            }
        }.awaitAll().filterNotNull().sortedBy { it.millis }
    }

    suspend fun upload(
        file: Path, title: String, description: String, line: UploadLine?, resumeKey: String?,
        control: UploadControl?, onProgress: suspend (UploadProgress) -> Unit
    ): SubmissionPart = withContext(Dispatchers.IO) {
        require(title.isNotBlank() && title.length <= 80) { "分P标题不能为空且不能超过80字" }
        val account = request.memberId()
        val checkpoint = UploadCheckpoint(store, account, resumeKey, title)
        val session = UploadFile(file).use { source ->
            checkpoint.use { saved ->
                onProgress(UploadProgress(0, 0, 0, source.size, UploadStage.PREPARING))
                val hash = if (resumeKey == null) null else source.digest()
                suspend fun startSession(): UploadSession {
                    val current = stage(UploadStage.PREPARING) {
                        request.asMember(account) { initialize(source.name, source.size, line, hash) }
                    }
                    checkpoint.save(current)
                    return current
                }

                if (saved != null) {
                    require(saved.hash == hash && saved.total == source.size) { "文件已变更,请更换断点标识或放弃旧断点" }
                    saved.validate()
                }
                var current = saved ?: startSession()
                try {
                    current.transfer(source, account, checkpoint, control, onProgress)
                } catch (ex: UploadException) {
                    //仅在恢复旧断点且上传节点明确拒绝会话时重建一次,网络超时不重发合并请求
                    if (saved == null || ex.error.status !in setOf(401, 403, 404)) throw ex
                    current = startSession()
                    onProgress(UploadProgress(0, current.chunks, 0, source.size, UploadStage.UPLOADING))
                    current.transfer(source, account, checkpoint, control, onProgress)
                }
                current
            }
        }
        (val chunks, val total, val cid, val uri) = session
        try {
            onProgress(UploadProgress(chunks, chunks, total, total, UploadStage.COMPLETED))
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            //合并已成功,完成通知异常不能让调用方误以为需要重传
        }
        SubmissionPart(uri.substringAfterLast('/').substringBeforeLast('.'), cid, title, description, account)
    }

    private suspend fun UploadSession.transfer(
        source: UploadFile, account: String, checkpoint: UploadCheckpoint, control: UploadControl?,
        onProgress: suspend (UploadProgress) -> Unit
    ) {
        val target = uploadUrl(endpoint, uri)
        uploadParts(source, target, checkpoint, control, onProgress)
        control?.awaitResume()
        check(parts.size == chunks) { "分片未全部上传" }
        onProgress(UploadProgress(chunks, chunks, total, total, UploadStage.MERGING))
        source.checkUnchanged()
        check(request.memberId() == account) { "上传期间账号已切换" }
        checkpoint.save(this)
        val finish = common(cid) + parameters("name" to source.name, "uploadId" to uploadId)
        stage(UploadStage.MERGING) {
            val body = mapOf("parts" to parts.sortedBy { it.partNumber })
            response(http.upload(target, auth, finish, body = body).first)
        }
    }

    /**
     * 自动模式下初始化失败可重新申请一次线路,已上传的分片始终使用原会话
     */
    private suspend fun initialize(name: String, total: Long, line: UploadLine?, hash: String?): UploadSession {
        val params = parameters("name" to name, "size" to total, "r" to "upos", "profile" to profile, "ssl" to 1)
        val data = preupload(params + lineParameters(line), BiliAuthentication.SESSION)
        try {
            return start(data, total, hash)
        } catch (ex: BiliApiException) {
            if (line != null || !ex.uncertain) throw ex
            val host = data.requiredText("endpoint").removePrefix("https:").removePrefix("//").trimEnd('/')
            val alternative = probe().firstOrNull { !it.line.probeUrl.contains("//$host/") } ?: throw ex
            val retry = preupload(params + lineParameters(alternative.line), BiliAuthentication.SESSION)
            return start(retry, total, hash)
        }
    }

    private suspend fun start(data: JsonNode, total: Long, hash: String?): UploadSession {
        val endpoint = data.requiredText("endpoint")
        val uri = data.requiredText("upos_uri")
        val target = uploadUrl(endpoint, uri)
        val auth = data.requiredText("auth")
        val cid = data.requiredText("biz_id")
        val chunkSize = data.requiredInt("chunk_size")
        if (chunkSize !in 1..64 * 1024 * 1024 || (cid.toLongOrNull() ?: 0) <= 0) invalidResponse()
        val chunks = (total - 1) / chunkSize + 1
        if (chunks > 100_000) invalidResponse()
        val init = common(cid) + parameters("uploads" to "", "filesize" to total, "partsize" to chunkSize)
        val uploadId = response(http.upload(target, auth, init).first).requiredText("upload_id")
        val threads = data.path("threads").asInt(1).coerceIn(1, 8)
        return UploadSession(endpoint, uri, auth, cid, total, chunkSize, chunks.toInt(), uploadId, hash, threads)
    }

    private fun common(cid: String) = parameters("output" to "json", "profile" to profile, "biz_id" to cid)

    private suspend fun UploadSession.uploadParts(
        source: UploadFile, target: Url, checkpoint: UploadCheckpoint, control: UploadControl?,
        onProgress: suspend (UploadProgress) -> Unit
    ) = coroutineScope {
        val lock = Mutex()
        val completed = parts.mapTo(mutableSetOf()) { it.partNumber }
        val next = AtomicInteger(1)
        var uploaded = completed.sumOf { size(it).toLong() }
        if (completed.isNotEmpty()) onProgress(UploadProgress(parts.size, chunks, uploaded, total, UploadStage.UPLOADING))
        //所有并发分片的缓冲区总量不超过64MB
        val workers = minOf(chunks, threads, http.config.uploadConcurrency, 64 * 1024 * 1024 / chunkSize)
        List(workers) {
            async {
                while (true) {
                    ensureActive()
                    control?.awaitResume()
                    val number = next.getAndIncrement()
                    if (number > chunks) break
                    if (number in completed) continue
                    val part = stage(UploadStage.UPLOADING) { put(source, target, number) }
                    lock.withLock {
                        checkpoint.save(this@uploadParts, part)
                        uploaded += size(number)
                        onProgress(UploadProgress(parts.size, chunks, uploaded, total, UploadStage.UPLOADING))
                    }
                }
            }
        }.awaitAll()
    }

    private suspend fun UploadSession.put(source: UploadFile, target: Url, number: Int): UploadedPart {
        val start = (number - 1L) * chunkSize
        val size = size(number)
        val bytes = source.read(start, size)
        val query = parameters(
            "partNumber" to number, "uploadId" to uploadId, "chunk" to number - 1, "chunks" to chunks,
            "size" to size, "start" to start, "end" to start + size, "total" to total
        )
        val [text, etag] = http.upload(target, auth, query, chunk = bytes)
        if (text.isBlank()) {
            if (etag.isNullOrBlank()) invalidResponse()
        } else if (text.trim() != "MULTIPART_PUT_SUCCESS") invalidResponse()
        return UploadedPart(number, etag?.takeIf { it.isNotBlank() } ?: "etag")
    }

    private suspend fun <T> stage(stage: UploadStage, action: suspend () -> T): T = try {
        action()
    } catch (ex: BiliApiException) {
        throw UploadException(stage, ex)
    }

    private fun lineParameters(line: UploadLine?): Map<String, String> {
        if (line == null) return emptyMap()
        require(line.os == "upos") { "仅支持UPOS线路" }
        val query = parseQueryString(line.query)
        return parameters("probe_version" to query["probe_version"], "upcdn" to query["upcdn"], "zone" to query["zone"])
    }

    private suspend fun preupload(params: Map<String, String>, authentication: BiliAuthentication): JsonNode =
        request.execute(
            BiliEndpoint(
                "/preupload", BiliService.MEMBER, authentication = authentication,
                responseField = null, checkCode = false, decode = { it.checkSuccess() }
            ), params
        )

    /**
     * 仅接受B站分配的HTTPS上传节点和对象路径
     */
    private fun uploadUrl(endpoint: String, uri: String): Url {
        val host = endpoint.removePrefix("https:").removePrefix("//").trimEnd('/')
        if (!trustedHost.matches(host) ||
            !uri.matches(Regex("upos://[a-zA-Z0-9_-]+/[a-zA-Z0-9_-]+(?:\\.[a-zA-Z0-9]+)?"))
        ) invalidResponse()
        return Url("https://$host/${uri.removePrefix("upos://")}")
    }

    private fun response(text: String): JsonNode {
        val data = try {
            Json.readJsonNode(text)
        } catch (_: Exception) {
            invalidResponse()
        }
        return data.checkSuccess()
    }

    private fun JsonNode.checkSuccess(): JsonNode {
        if (has("code")) checkBusinessCode()
        if (requiredInt("OK") != 1) throw BiliApiException(BiliErrorKind.BUSINESS)
        return this
    }

    private fun invalidResponse(): Nothing = throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
}
