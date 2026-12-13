package com.blr19c.falowp.bot.adapter.qqnative.core.storage

import org.jetbrains.exposed.v1.core.BlobColumnType
import org.jetbrains.exposed.v1.core.IColumnType
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect

/**
 * MySQL 使用长二进制字段，避免原文超过 64 KiB 时写入失败
 */
internal class LongBlobColumnType(
    private val delegate: BlobColumnType = BlobColumnType()
) : IColumnType<ExposedBlob> by delegate {
    override fun sqlType(): String =
        if (currentDialect is MysqlDialect) "LONGBLOB" else delegate.sqlType()
}
