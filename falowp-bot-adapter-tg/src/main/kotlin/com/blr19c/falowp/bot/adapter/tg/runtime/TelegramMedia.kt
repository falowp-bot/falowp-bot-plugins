package com.blr19c.falowp.bot.adapter.tg.runtime

import com.blr19c.falowp.bot.adapter.tg.api.TelegramClient
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.expand.ImageUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.net.URI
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
    private var closed = false

    private class Entry(val path: Path, val size: Long, var expires: Long)
    private class Avatar(val image: ImageUrl, val expires: Long)

    suspend fun avatar(userId: Long): ImageUrl {
        lock.withLock {
            avatars[userId]?.takeIf { it.expires > System.currentTimeMillis() }?.let { return it.image }
        }
        val photo = optional {
            client.call("getUserProfilePhotos", mapOf("user_id" to userId, "limit" to 1))
                .path("photos").path(0).firstOrNull()
        }
        val image = photo?.let { file(it) }?.let { ImageUrl(it.toString()) } ?: ImageUrl.empty()
        lock.withLock {
            if (!closed && avatars.size < 4096) {
                avatars[userId] = Avatar(image, System.currentTimeMillis() + minOf(retention, 30 * 60_000L))
            }
        }
        return image
    }

    suspend fun file(node: JsonNode): URI? = optional {
        val id = node.path("file_id").asString("")
        if (id.isBlank() || node.path("file_size").asLong(0) > 20 * 1024 * 1024) return@optional null
        lock.withLock {
            if (closed) return@optional null
            files[id]?.let {
                it.expires = System.currentTimeMillis() + retention
                return@optional it.path.toUri()
            }
        }
        val file = client.getFile(id)
        val bytes = client.download(file)
        val extension = file.path.orEmpty().substringAfterLast('.', "").takeIf {
            it.length in 1..10 && it.all(Char::isLetterOrDigit)
        } ?: "bin"
        withContext(Dispatchers.IO) {
            lock.withLock {
                if (closed) return@withContext null
                files[id]?.let { return@withContext it.path.toUri() }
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
                path.toUri()
            }
        }
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: Exception) {
        log().warn("TG 媒体不可用，保留其余消息内容，原因={}", ex.javaClass.simpleName)
        null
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
