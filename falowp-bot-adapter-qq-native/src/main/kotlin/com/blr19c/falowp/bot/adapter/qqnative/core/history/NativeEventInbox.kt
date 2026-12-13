package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.history.NativeEventInbox.Entry
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.mapper
import tools.jackson.databind.JsonNode
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.*

/**
 * 原生回调先入库，业务处理成功后再确认，重启时按接收顺序恢复
 */
internal interface NativeEventInbox {
    data class Entry(val id: String?, val event: JsonNode)

    fun pending(): List<Entry>
    fun append(event: JsonNode): Entry
    fun acknowledge(entry: Entry)
}

internal class FileEventInbox(private val directory: Path? = null) : NativeEventInbox {
    private var sequence = 0L

    init {
        directory?.let {
            Files.createDirectories(it)
            sequence = paths().maxOfOrNull { path -> path.fileName.toString().substringBefore("-").toLong() } ?: 0L
        }
    }

    private fun paths(): List<Path> = directory?.let {
        Files.newDirectoryStream(it, "*.json").use { paths -> paths.toList().sortedBy { p -> p.fileName.toString() } }
    } ?: emptyList()

    @Synchronized
    override fun pending(): List<Entry> = paths().map { path ->
        Entry(path.fileName.toString(), Files.newInputStream(path).use { mapper.readTree(it) })
    }

    @Synchronized
    override fun append(event: JsonNode): Entry {
        val copy = event.deepCopy()
        val dir = directory ?: return Entry(null, copy)
        val destination = dir.resolve("%020d-%s.json".format(++sequence, UUID.randomUUID()))
        val temporary = Files.createTempFile(dir, ".event-", ".tmp")
        try {
            FileChannel.open(temporary, WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(mapper.writeValueAsBytes(copy))
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE)
            syncDirectory()
        } finally {
            Files.deleteIfExists(temporary)
        }
        return Entry(destination.fileName.toString(), copy)
    }

    @Synchronized
    override fun acknowledge(entry: Entry) {
        val dir = directory ?: return
        entry.id?.let {
            Files.deleteIfExists(dir.resolve(it))
            syncDirectory()
        }
    }

    private fun syncDirectory() {
        directory?.let { FileChannel.open(it, READ).use { channel -> channel.force(true) } }
    }
}
