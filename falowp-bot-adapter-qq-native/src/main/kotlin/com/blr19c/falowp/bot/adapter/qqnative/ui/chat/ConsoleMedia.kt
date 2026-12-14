package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.adapter.message.OutboundMedia
import com.blr19c.falowp.bot.adapter.qqnative.core.QQNativeAccount
import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeConversation
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeOutgoingChain
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeOutgoingPart
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeMedia
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.audit.audit
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.http.ConsoleHeaders
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.utils.io.*
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tools.jackson.databind.JsonNode

private val downloads = Semaphore(4)
private val uploads = Semaphore(2)

private fun limit(type: String) = when (type) {
    "image" -> 20L
    "voice" -> 10L
    "file", "video" -> 100L
    else -> throw IllegalArgumentException("不支持的媒体类型")
} * 1024 * 1024

/**
 * 不接受客户端指定的地址或路径，文件只能下载，图片和视频按实际文件头设置类型
 */
internal suspend fun ApplicationCall.respondChatMedia(account: QQNativeAccount, body: JsonNode, sessions: ConsoleSessions) {
    val target = body.chatTarget()
    val message = body.path("message").asString("")
    val index = body.path("index").asInt(-1)
    val type = body.path("type").asString("")
    val max = limit(type)
    require(index >= 0 && message.matches(Regex("-?[0-9]{1,20}")))
    downloads.withPermit {
        val path = account.chats.download(target, message, index, type, max)
        val size = withContext(Dispatchers.IO) { Files.size(path) }
        require(size in 1..max)
        val wave = if (type == "voice") account.chats.voice(path) else null
        if (!sessions.valid(this)) return@withPermit respond(HttpStatusCode.Unauthorized)
        if (wave != null) return@withPermit respondBytes(wave, ContentType.parse("audio/wav"))
        val content = when (type) {
            "image" -> withContext(Dispatchers.IO) { imageType(path) }
            "video" -> ContentType.parse("video/mp4")
            else -> ContentType.Application.OctetStream
        }
        response.header(HttpHeaders.ContentDisposition, "attachment")
        respondOutputStream(content, contentLength = size) {
            Files.newInputStream(path).use { it.copyTo(this) }
        }
    }
}

private fun imageType(path: Path): ContentType {
    val header = Files.newInputStream(path).use { it.readNBytes(12).toString(Charsets.ISO_8859_1) }
    return when {
        header.startsWith("\u00ff\u00d8\u00ff") -> ContentType.Image.JPEG
        header.startsWith("\u0089PNG\r\n\u001a\n") -> ContentType.Image.PNG
        header.startsWith("GIF8") -> ContentType.Image.GIF
        header.startsWith("BM") -> ContentType.parse("image/bmp")
        header.startsWith("RIFF") && header.endsWith("WEBP") -> ContentType.parse("image/webp")
        else -> throw IllegalArgumentException("不支持的图片格式")
    }
}

/**
 * 校验当前会话对目标账号和聊天对象的访问权限
 */
internal fun ApplicationCall.checkChat(sessions: ConsoleSessions, target: QQNativeConversation) {
    val kind = if (target is QQNativeConversation.Group) "groups" else "friends"
    val account = request.headers[ConsoleHeaders.ACCOUNT]
    if (!sessions.permissions(this).permits(account, kind, target.id)) throw SecurityException()
}

/**
 * 以当前账号发送消息并返回消息回执
 */
internal suspend fun ApplicationCall.sendChat(
    current: QQNativeStatus, sessions: ConsoleSessions, target: QQNativeConversation,
    parts: List<QQNativeOutgoingPart>, reply: String? = null
) {
    checkChat(sessions, target)
    audit("发送消息", target.label())
    val account = current.chatAccount(request.headers[ConsoleHeaders.ACCOUNT])
    if (current.contacts(target is QQNativeConversation.Group).none { it.id == target.id }) throw SecurityException()
    val reference = reply?.let { account.chats.reference(target, it) }
    if (!sessions.valid(this)) return respond(HttpStatusCode.Unauthorized)
    (val id, val time) = account.messages.send(target, QQNativeOutgoingChain(parts), replyTo = reference).single()
    respond(mapOf("id" to id, "time" to time))
}

/**
 * 每个附件独立发送并返回回执。原始文件名仅用于展示，上传内容按实际读取字节数限制
 */
internal suspend fun ApplicationCall.uploadChatMedia(status: () -> QQNativeStatus, sessions: ConsoleSessions) {
    val headers = request.headers
    status().chatAccount(headers[ConsoleHeaders.ACCOUNT])
    require(request.contentType().match(ContentType.Application.OctetStream))
    val target = chatTarget(headers[ConsoleHeaders.KIND], headers[ConsoleHeaders.TARGET])
    checkChat(sessions, target)
    val type = headers[ConsoleHeaders.TYPE].orEmpty()
    val max = limit(type)
    val name = URLDecoder.decode(headers[ConsoleHeaders.NAME].orEmpty(), Charsets.UTF_8)
    require(name.isNotBlank() && name.length <= 180 && name != "." && name != "..")
    require(name.none { it.isISOControl() || it in "/\\:" || it in '\u202a'..'\u202e' })
    if ((request.contentLength() ?: 0L) > max) return respond(HttpStatusCode.PayloadTooLarge)
    uploads.withPermit {
        withContext(Dispatchers.IO) {
            val upload = Files.createTempFile("qq-chat-", if (type == "video") ".mp4" else ".upload")
            try {
                val size = withTimeout(2.minutes) { receiveUpload(upload, max) }
                require(size > 0 && size == (request.contentLength() ?: size))
                val part = chatUploadPart(type, upload, name)
                sendChat(status(), sessions, target, listOf(part))
            } finally {
                Files.deleteIfExists(upload)
            }
        }
    }
}

internal fun chatUploadPart(type: String, upload: Path, name: String): QQNativeOutgoingPart = when (type) {
    "image" -> {
        imageType(upload)
        OutboundMedia.imagePart(upload, upload = true)
    }

    "video" -> {
        require(NativeMedia.isMp4(upload))
        QQNativeOutgoingPart.Video(upload)
    }

    "voice" -> {
        require(NativeMedia.voiceFormat(upload) != null)
        QQNativeOutgoingPart.Voice(upload)
    }

    "file" -> QQNativeOutgoingPart.File(upload, name)
    else -> throw IllegalArgumentException("无效的附件类型")
}

/**
 * 逐块写入附件，读取过程中检查实际大小，避免阻塞请求处理线程
 */
private suspend fun ApplicationCall.receiveUpload(path: Path, max: Long): Long {
    val channel = receiveChannel()
    return withContext(Dispatchers.IO) {
        var size = 0L
        Files.newOutputStream(path).buffered().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = channel.readAvailable(buffer)
                if (count < 0) break
                size += count
                require(size <= max)
                output.write(buffer, 0, count)
            }
        }
        size
    }
}
