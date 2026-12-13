package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/**
 * 摘要计算和并发分片读取共用同一个文件句柄,按绝对位置读取不改变其他分片的偏移
 */
internal class UploadFile(private val file: Path) : Closeable {
    init {
        require(Files.isRegularFile(file)) { "视频文件无效" }
    }

    val name: String = file.fileName.toString()
    val size = Files.size(file).also { require(it > 0) { "视频文件不能为空" } }
    private val modified = Files.getLastModifiedTime(file)
    private val channel = FileChannel.open(file)

    suspend fun digest(): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val block = ByteBuffer.allocate(128 * 1024)
        var offset = 0L
        while (offset < size) {
            ensureActive()
            val count = channel.read(block, offset)
            check(count > 0) { "上传期间视频文件变短" }
            digest.update(block.array(), 0, count)
            offset += count
            block.clear()
        }
        checkUnchanged()
        digest.digest().toHexString()
    }

    suspend fun read(start: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        val buffer = ByteBuffer.allocate(length)
        while (buffer.hasRemaining()) {
            ensureActive()
            check(channel.read(buffer, start + buffer.position()) > 0) { "上传期间视频文件变短" }
        }
        checkUnchanged()
        buffer.array()
    }

    fun checkUnchanged() {
        check(Files.size(file) == size && Files.getLastModifiedTime(file) == modified) { "上传期间视频文件已变更" }
    }

    override fun close() = channel.close()
}
