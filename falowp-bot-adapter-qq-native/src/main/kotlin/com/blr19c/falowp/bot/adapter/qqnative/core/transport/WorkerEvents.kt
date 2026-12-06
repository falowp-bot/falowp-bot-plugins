package com.blr19c.falowp.bot.adapter.qqnative.core.transport

import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

/**
 * 使用独立本地套接字接收事件，避免 NTQQ 日志污染协议数据
 */
internal class WorkerEvents : AutoCloseable {
    private val directory = Files.createTempDirectory(
        "falowp-qq-", PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
    )
    val path: Path = directory.resolve("events.sock")
    private val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)

    init {
        try {
            server.bind(UnixDomainSocketAddress.of(path))
            server.configureBlocking(false)
        } catch (error: Exception) {
            close()
            throw error
        }
    }

    fun read(process: Process, consume: (String) -> Unit) {
        while (process.isAlive) {
            val connection = server.accept()
            if (connection != null) {
                connection.use {
                    Channels.newReader(it, StandardCharsets.UTF_8).buffered().forEachLine(consume)
                }
                return
            }
            // 安装客户端可能耗时较长，只有子进程退出才结束等待。
            Thread.sleep(50)
        }
        check(process.exitValue() == 0) { "QQNative 子进程在建立事件连接前退出：${process.exitValue()}" }
    }

    override fun close() {
        server.close()
        Files.deleteIfExists(path)
        Files.deleteIfExists(directory)
    }
}
