package com.blr19c.falowp.bot.plugins.ai.resource

import com.blr19c.falowp.bot.system.web.webclient
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 附件大小检查与有界读取,复用系统HTTP连接池
 */
internal object AiResourceLoader {
    private suspend fun <T> withClient(block: suspend (HttpClient) -> T): T =
        webclient().config { followRedirects = false }.use { block(it) }

    suspend fun size(source: AiResourceSource, maxBytes: Long): Long {
        if (source.size > maxBytes) throw resourceTooLarge(maxBytes)
        val size = when {
            source.value.startsWith("file:") -> withContext(Dispatchers.IO) {
                val path = Path.of(URI(source.value))
                if (!Files.isRegularFile(path)) throw ResourceRejected("附件不是普通文件,未传输")
                Files.size(path)
            }

            remote(source.value) -> withClient { client ->
                client.head(source.value) {
                    header(HttpHeaders.AcceptEncoding, "identity")
                    timeout { requestTimeoutMillis = 5000 }
                }
            }.let { response ->
                if (!response.status.isSuccess()) throw ResourceRejected("无法确认附件大小,未传输")
                response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    ?: throw ResourceRejected("无法确认附件大小,未传输")
            }

            source.type == "image" -> base64Size(source.value)
            else -> throw ResourceRejected("不支持的附件地址,未传输")
        }
        if (size < 0) throw ResourceRejected("无法确认附件大小,未传输")
        if (size > maxBytes) throw resourceTooLarge(maxBytes)
        return size
    }

    suspend fun load(source: AiResourceSource, maxBytes: Long): ByteArray = when {
        source.value.startsWith("file:") -> readFile(Path.of(URI(source.value)), maxBytes)
        remote(source.value) -> withClient { client ->
            client.prepareGet(source.value) {
                header(HttpHeaders.AcceptEncoding, "identity")
                timeout { requestTimeoutMillis = 15000 }
            }.execute { response ->
                check(response.status.isSuccess()) { "附件下载失败" }
                val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    ?: throw ResourceRejected("无法确认附件大小,未传输")
                if (length !in 0..maxBytes) throw resourceTooLarge(maxBytes)
                if (response.headers[HttpHeaders.ContentEncoding]?.let { it != "identity" } == true) {
                    throw ResourceRejected("不支持压缩传输的附件")
                }
                val input = response.bodyAsChannel()
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.readAvailable(buffer)
                    if (count < 0) break
                    if (output.size().toLong() + count > maxBytes || output.size().toLong() + count > length) {
                        throw resourceTooLarge(maxBytes)
                    }
                    output.write(buffer, 0, count)
                }
                check(output.size().toLong() == length) { "附件下载不完整" }
                output.toByteArray()
            }
        }

        else -> {
            if (base64Size(source.value) > maxBytes) throw resourceTooLarge(maxBytes)
            Base64.getDecoder().decode(base64(source.value))
        }
    }

    suspend fun readFile(path: Path, maxBytes: Long): ByteArray = withContext(Dispatchers.IO) {
        if (!Files.isRegularFile(path)) throw ResourceRejected("附件不是普通文件,未传输")
        if (Files.size(path) > maxBytes) throw resourceTooLarge(maxBytes)
        Files.newInputStream(path).use { input ->
            val bytes = input.readNBytes((maxBytes + 1).toInt())
            if (bytes.size > maxBytes) throw resourceTooLarge(maxBytes)
            bytes
        }
    }

    private fun remote(value: String): Boolean = value.startsWith("https://") || value.startsWith("http://")
    private fun base64(value: String): String = if (value.startsWith("data:")) value.substringAfter(",") else value
    private fun base64Size(value: String): Long {
        val data = base64(value)
        require(data.length % 4 == 0) { "图片Base64不完整" }
        return data.length.toLong() / 4 * 3 - data.takeLast(2).count { it == '=' }
    }

    fun mime(bytes: ByteArray): String {
        val header = String(bytes, 0, minOf(bytes.size, 16), Charsets.ISO_8859_1)
        return when {
            header.startsWith("%PDF-") -> "application/pdf"
            header.length >= 12 && header.startsWith("RIFF") && header.substring(8).startsWith("WAVE") -> "audio/wav"
            header.length >= 12 && header.startsWith("RIFF") && header.substring(8).startsWith("WEBP") -> "image/webp"
            header.startsWith("ID3") || bytes.size >= 2 && bytes[0] == 0xff.toByte() &&
                    bytes[1].toInt() and 0xe0 == 0xe0 -> "audio/mpeg"

            header.startsWith("OggS") -> "audio/ogg"
            header.length >= 8 && header.substring(4).startsWith("ftyp") -> "video/mp4"
            else -> java.net.URLConnection.guessContentTypeFromStream(bytes.inputStream()) ?: "application/octet-stream"
        }
    }
}
