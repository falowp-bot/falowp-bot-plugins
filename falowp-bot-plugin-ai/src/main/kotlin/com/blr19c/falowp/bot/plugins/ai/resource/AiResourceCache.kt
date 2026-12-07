package com.blr19c.falowp.bot.plugins.ai.resource

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 附件登记与缓存副本,过期清理由系统任务调度
 */
internal object AiResourceCache {
    private class Entry(val source: AiResourceSource, val info: AiResource, val limit: Long) {
        val mutex = Mutex()
        var file: Path? = null
    }

    private val entries = ConcurrentHashMap<String, Entry>()
    private val transfers = Semaphore(8)
    private val directory by lazy {
        Files.createTempDirectory("falowp-ai-resources-").also { path ->
            Runtime.getRuntime().addShutdownHook(Thread({
                path.toFile().deleteRecursively()
            }, "ai-resource-cleanup"))
        }
    }

    fun register(source: AiResourceSource, size: Long, maxBytes: Long, lifetime: Long): AiResource {
        val id = UUID.randomUUID().toString()
        val info = AiResource(id, source.type, source.name.take(255), size, System.currentTimeMillis() + lifetime)
        val entry = Entry(source, info, maxBytes)
        synchronized(entries) {
            if (entries.size >= 1024) throw ResourceRejected("附件缓存已满,未传输")
            entries[id] = entry
        }
        return info
    }

    /**
     * ID代表已登记的附件,不接收客户端提供的路径或URL
     */
    suspend fun read(id: String): AiResourceData? {
        val entry = entries[id] ?: return null
        return transfers.withPermit {
            entry.mutex.withLock {
                if (expired(entry) || entries[id] !== entry) return@withLock null
                val maxBytes = minOf(entry.limit, AiConfig.resourceMaxBytes())
                if (entry.info.size > maxBytes) throw resourceTooLarge(maxBytes)
                val bytes = entry.file?.let { AiResourceLoader.readFile(it, maxBytes) } ?: AiResourceLoader.load(
                    entry.source,
                    maxBytes
                )
                if (expired(entry) || entries[id] !== entry) return@withLock null
                if (entry.file == null) {
                    withContext(Dispatchers.IO) {
                        val path = directory.resolve(id)
                        try {
                            Files.write(path, bytes)
                            entry.file = path
                        } catch (ex: Exception) {
                            Files.deleteIfExists(path)
                            throw ex
                        }
                    }
                }
                AiResourceData(bytes, AiResourceLoader.mime(bytes))
            }
        }
    }

    private fun expired(entry: Entry): Boolean = System.currentTimeMillis() >= entry.info.expiresAt

    private suspend fun remove(id: String, entry: Entry) {
        entries.remove(id, entry)
        entry.mutex.withLock {
            withContext(Dispatchers.IO) { entry.file?.let { Files.deleteIfExists(it) } }
        }
    }

    suspend fun clear() {
        val removed = synchronized(entries) { entries.toMap().also { entries.clear() } }
        for ([id, entry] in removed) {
            remove(id, entry)
        }
    }

    suspend fun cleanUp() {
        entries.forEach { [id, entry] -> if (expired(entry)) remove(id, entry) }
    }
}
