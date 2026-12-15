package com.blr19c.falowp.bot.adapter.tg.runtime

import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.adapter.tg.api.TelegramMediaType
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.resource.MediaMetadata
import com.blr19c.falowp.bot.system.resource.MediaResource
import com.blr19c.falowp.bot.system.resource.MediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

/**
 * Telegram 下载地址包含机器人令牌，仅向插件交付有时限的本地文件
 * 单个实例最多缓存 512 MiB，容量不足时保留仍在使用的文件
 */
internal class TelegramMedia(private val client: TelegramClient, minutes: Int) : Log {
    private val directory = Files.createTempDirectory("falowp-tg-")
    private val retention = minutes * 60_000L
    private val lock = Mutex()
    private val files = mutableMapOf<String, Entry>()
    private val avatars = mutableMapOf<Long, Avatar>()
    private var size = 0L
    private val loading = Array(32) { Mutex() }

    @Volatile
    private var closed = false

    private class Entry(val path: Path, val size: Long, var expires: Long)
    private class Avatar(val image: MediaResource, val expires: Long)

    /**
     * 仅在调用方读取头像时查询照片。多个消息对象共用有效期内的结果
     */
    suspend fun avatar(userId: Long): MediaResource = lock.withLock {
        ensureOpen()
        val now = System.currentTimeMillis()
        avatars[userId]?.takeIf { it.expires > now }?.let { return it.image }
        val image = avatarResource(userId)
        if (avatars.size < 4096) avatars[userId] = Avatar(image, now + minOf(retention, 30 * 60_000L))
        image
    }

    private fun avatarResource(userId: Long) = MediaResource.lazy(source = object : MediaSource {
        override fun checkActive() = ensureOpen()

        override suspend fun load(): File {
            val photo = client.call("getUserProfilePhotos", mapOf("user_id" to userId, "limit" to 1))
                .path("photos").path(0).firstOrNull()
            return (photo?.let { file(it) } ?: MediaResource.empty()).toFile()
        }
    })

    private fun ensureOpen() {
        check(!closed) { "Telegram 媒体会话已关闭" }
    }

    /**
     * 仅原机器人以相同媒体类型发送时可以直接复用file_id
     */
    internal inner class Source(
        private val id: String,
        val type: TelegramMediaType?
    ) : MediaSource {
        override fun checkActive() = ensureOpen()

        fun reusable(sender: TelegramClient, target: TelegramMediaType): String? =
            id.takeIf { sender === client && type == target }

        override suspend fun load(): File = loading[(id.hashCode() and Int.MAX_VALUE) % loading.size].withLock {
            ensureOpen()
            download(id)
        }
    }

    fun file(node: JsonNode, type: TelegramMediaType? = null): MediaResource? {
        val id = node.path("file_id").asString("")
        if (id.isBlank()) return null
        val size = node.path("file_size").asLong(0).takeIf { it > 0 }
        val metadata = MediaMetadata(
            name = node.path("file_name").asString("").ifBlank { null },
            contentType = node.path("mime_type").asString("").ifBlank { null },
            size = size,
            contentId = node.path("file_unique_id").asString("").takeIf { it.isNotBlank() }?.let { "tg:$it" }
        )
        return MediaResource.lazy(metadata, Source(id, type))
    }

    private suspend fun download(id: String): File {
        lock.withLock {
            ensureOpen()
            files[id]?.let {
                if (Files.isRegularFile(it.path)) {
                    it.expires = System.currentTimeMillis() + retention
                    return it.path.toFile()
                }
                size -= it.size
                files.remove(id)
            }
        }
        val file = client.getFile(id)
        val bytes = client.download(file)
        val extension = file.path.orEmpty().substringAfterLast('.', "").takeIf {
            it.length in 1..10 && it.all(Char::isLetterOrDigit)
        } ?: "bin"
        return withContext(Dispatchers.IO) {
            lock.withLock { store(id, bytes, extension) }
        }
    }

    /**
     * 在持有缓存锁的 IO 线程中写入完整文件，再更新容量统计
     */
    private fun store(id: String, bytes: ByteArray, extension: String): File {
        ensureOpen()
        check(size + bytes.size <= 512L * 1024 * 1024 && files.size < 8192) { "TG 临时文件容量已满" }
        val path = Files.createTempFile(directory, "media-", ".$extension")
        try {
            Files.write(path, bytes)
        } catch (ex: Exception) {
            Files.deleteIfExists(path)
            throw ex
        }
        files[id] = Entry(path, bytes.size.toLong(), System.currentTimeMillis() + retention)
        size += bytes.size
        return path.toFile()
    }

    suspend fun cleanup(stop: Boolean = false) = withContext(Dispatchers.IO) {
        lock.withLock { removeExpired(stop) }
    }

    private fun removeExpired(stop: Boolean) {
        if (stop) closed = true
        val now = System.currentTimeMillis()
        avatars.values.removeIf { stop || it.expires <= now }
        files.values.removeIf { entry ->
            if (!stop && entry.expires > now) return@removeIf false
            try {
                Files.deleteIfExists(entry.path)
                size -= entry.size
                true
            } catch (ex: Exception) {
                log().warn("TG 临时文件清理失败，原因={}", ex.javaClass.simpleName)
                false
            }
        }
        if (stop && files.isEmpty()) Files.deleteIfExists(directory)
    }
}
