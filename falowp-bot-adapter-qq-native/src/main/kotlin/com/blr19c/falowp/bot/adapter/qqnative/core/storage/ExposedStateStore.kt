package com.blr19c.falowp.bot.adapter.qqnative.core.storage

import com.blr19c.falowp.bot.plugins.db.multiTransaction
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.upsert

@Suppress("ExposedReference")
private object StateTable : Table("qq-native-state") {
    val name = varchar("name", 128)
    val payload = registerColumn("payload", LongBlobColumnType())
    override val primaryKey = PrimaryKey(name)
}

/**
 * 使用实例标识隔离不同管理台的登录资料和设备状态
 */
internal class ExposedStateStore(private val database: String?) {
    private val table by lazy {
        multiTransaction(database) { SchemaUtils.create(StateTable) }
        StateTable
    }

    fun record(key: String): StateRecord = object : StateRecord {
        override fun read(): ByteArray? = with(table) {
            multiTransaction(database) {
                select(payload).where { name eq key }.singleOrNull()?.get(payload)?.bytes
            }
        }

        override fun write(value: ByteArray) {
            with(table) {
                multiTransaction(database) {
                    upsert {
                        it[name] = key
                        it[payload] = ExposedBlob(value)
                    }
                }
            }
        }

        override fun delete() {
            with(table) {
                multiTransaction(database) { deleteWhere { name eq key } }
            }
        }
    }
}
