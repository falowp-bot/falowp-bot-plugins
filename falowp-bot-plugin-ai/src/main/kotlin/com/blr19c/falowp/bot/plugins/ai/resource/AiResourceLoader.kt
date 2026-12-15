package com.blr19c.falowp.bot.plugins.ai.resource

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

/**
 * 登记时只确认长度，实际请求附件时再有界读取
 */
internal object AiResourceLoader {
    suspend fun size(source: AiResourceSource, maxBytes: Long): Long {
        val size = source.resource.size() ?: throw ResourceRejected("无法确认附件大小,未传输")
        if (size !in 0..maxBytes) throw resourceTooLarge(maxBytes)
        return size
    }

    suspend fun load(source: AiResourceSource, maxBytes: Long): ByteArray = try {
        source.resource.toBytes(maxBytes.coerceAtMost(Int.MAX_VALUE - 1L).toInt())
    } catch (_: IllegalArgumentException) {
        throw ResourceRejected("附件无效或超过大小限制,未传输")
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
