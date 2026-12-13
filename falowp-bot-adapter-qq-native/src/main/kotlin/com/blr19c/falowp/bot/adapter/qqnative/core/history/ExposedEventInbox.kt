package com.blr19c.falowp.bot.adapter.qqnative.core.history

import com.blr19c.falowp.bot.adapter.qqnative.core.history.NativeEventInbox.Entry
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.mapper
import com.blr19c.falowp.bot.adapter.qqnative.core.storage.LongBlobColumnType
import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.plugins.db.multiTransaction
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import tools.jackson.databind.JsonNode

@Suppress("ExposedReference")
private object EventTable : Table("qq-native-event") {
    val id = long("id").autoIncrement()
    val instance = varchar("instance", 64)
    val account = varchar("account", 64)
    val payload = registerColumn("payload", LongBlobColumnType())
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, instance, account, id)
    }
}

/**
 * 按实例和账号隔离待处理回调，确认成功后删除原文
 */
internal class ExposedEventInbox(storage: NativeStorage, private val accountId: String) : NativeEventInbox {
    private val database = storage.database
    private val instanceId = storage.instance

    init {
        multiTransaction(database) { SchemaUtils.create(EventTable) }
    }

    private fun scope() = (EventTable.instance eq instanceId) and (EventTable.account eq accountId)

    override fun pending(): List<Entry> = multiTransaction(database) {
        EventTable.select(EventTable.id, EventTable.payload).where { scope() }
            .orderBy(EventTable.id).map {
                Entry(it[EventTable.id].toString(), mapper.readTree(it[EventTable.payload].bytes))
            }
    }

    override fun append(event: JsonNode): Entry {
        val bytes = mapper.writeValueAsBytes(event)
        val id = multiTransaction(database) {
            EventTable.insert {
                it[instance] = instanceId
                it[account] = accountId
                it[payload] = ExposedBlob(bytes)
            }[EventTable.id]
        }
        return Entry(id.toString(), event.deepCopy())
    }

    override fun acknowledge(entry: Entry) {
        val key = entry.id?.toLong() ?: return
        multiTransaction(database) { EventTable.deleteWhere { scope() and (id eq key) } }
    }
}
