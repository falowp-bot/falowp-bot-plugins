package com.blr19c.falowp.bot.adapter.qqnative.core.storage

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions

/**
 * 以完整记录为单位保存登录资料和会话状态
 */
internal interface StateRecord {
    fun read(): ByteArray?
    fun write(value: ByteArray)
    fun delete()
}

internal class FileStateRecord(private val file: Path) : StateRecord {
    override fun read(): ByteArray? = if (Files.notExists(file)) null else Files.readAllBytes(file)

    override fun write(value: ByteArray) {
        Files.createDirectories(file.parent)
        val permissions = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
        val temp = Files.createTempFile(file.parent, ".state-", ".tmp", permissions)
        try {
            Files.write(temp, value)
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override fun delete() {
        Files.deleteIfExists(file)
    }
}
