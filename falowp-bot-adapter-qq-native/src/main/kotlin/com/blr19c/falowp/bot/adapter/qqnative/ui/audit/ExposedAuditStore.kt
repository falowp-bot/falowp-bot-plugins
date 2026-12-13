package com.blr19c.falowp.bot.adapter.qqnative.ui.audit

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.plugins.db.multiTransaction
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*

@Suppress("ExposedReference")
private object AuditTable : Table("qq-native-audit") {
    val id = long("id").autoIncrement()
    val instance = varchar("instance", 64)
    val time = long("time")
    val actor = text("actor")
    val device = text("device")
    val address = text("address")
    val action = text("action")
    val detail = text("detail")
    val status = integer("status")
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, instance, id)
    }
}

/**
 * 仅清理当前实例的审计记录，避免其他实例的操作占用保留额度
 */
internal class ExposedAuditStore(storage: NativeStorage) : AuditStore {
    private val database = storage.database
    private val instanceId = storage.instance

    init {
        multiTransaction(database) { SchemaUtils.create(AuditTable) }
    }

    private fun prune() = with(AuditTable) {
        val cutoff = AuditStore.cutoff()
        val boundary = select(id).where { instance eq instanceId }.orderBy(id, SortOrder.DESC)
            .offset(AuditStore.LIMIT.toLong()).limit(1).singleOrNull()?.get(id)
        deleteWhere {
            val expired = time less cutoff
            (instance eq instanceId) and if (boundary == null) expired else expired or (id lessEq boundary)
        }
    }

    override fun append(record: AuditRecord) {
        multiTransaction(database) {
            AuditTable.insert {
                it[instance] = instanceId
                it[time] = record.time
                it[actor] = record.actor
                it[device] = record.device
                it[address] = record.address
                it[action] = record.action
                it[detail] = record.detail
                it[status] = record.status
            }
            prune()
        }
    }

    override fun list(): List<AuditRecord> = multiTransaction(database) {
        prune()
        with(AuditTable) {
            selectAll().where { instance eq instanceId }.orderBy(id, SortOrder.DESC).limit(AuditStore.LIMIT).map {
                AuditRecord(it[time], it[actor], it[device], it[address], it[action], it[detail], it[status], it[id])
            }
        }
    }
}
