package com.blr19c.falowp.bot.plugins.bili.api.submission.database

import com.blr19c.falowp.bot.plugins.bili.api.model.PageRequest
import com.blr19c.falowp.bot.plugins.bili.api.model.PageResult
import com.blr19c.falowp.bot.plugins.bili.api.submission.*
import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.*

/**
 * 投稿草稿、上传断点和投稿回执,与登录会话使用相同的数据源和会话标识
 */
class DatabaseSubmissionStore(
    private val sessionId: String = "default", private val databaseName: String? = null
) : IndexedSubmissionStore {
    private val mutex = Mutex()
    private var initialized = false

    private suspend fun initialize() = mutex.withLock {
        if (initialized) return@withLock
        suspendMultiTransaction(databaseName) { SchemaUtils.create(SubmissionTable, SubmissionIndexTable) }
        initialized = true
    }

    override suspend fun load(key: String): SubmissionRecord? {
        initialize()
        return suspendMultiTransaction(databaseName) {
            val row = SubmissionTable.selectAll().where { matches(key) }.singleOrNull()
                ?: return@suspendMultiTransaction null
            val index = with(SubmissionIndexTable) {
                selectAll().where { (session eq sessionId) and (record eq key) }.singleOrNull()?.let {
                    SubmissionIndex(it[account], it[kind], it[identifier], it[title], it[completed], it[total], it[updated])
                }
            }
            SubmissionRecord(row[SubmissionTable.payload], row[SubmissionTable.revision], index)
        }
    }

    override suspend fun replace(key: String, expected: String?, value: SubmissionRecord?): Boolean {
        initialize()
        try {
            return suspendMultiTransaction(databaseName) {
                val changed = when {
                    expected == null -> {
                        requireNotNull(value)
                        SubmissionTable.insert {
                            it[session] = sessionId
                            it[id] = key
                            it[revision] = value.revision
                            it[payload] = value.payload
                        }
                        true
                    }
                    value == null -> SubmissionTable.deleteWhere {
                        matches(key) and (revision eq expected)
                    } == 1
                    else -> SubmissionTable.update({ matches(key) and (SubmissionTable.revision eq expected) }) {
                        it[revision] = value.revision
                        it[payload] = value.payload
                    } == 1
                }
                if (changed) {
                    SubmissionIndexTable.deleteWhere { (session eq sessionId) and (record eq key) }
                    value?.index?.let { entry ->
                        (val owner = account, val category = kind, val id, val name = title) = entry
                        (val done = completed, val size = total, val updatedAt) = entry
                        SubmissionIndexTable.insert {
                            it[session] = sessionId
                            it[record] = key
                            it[account] = owner
                            it[kind] = category
                            it[identifier] = id
                            it[title] = name
                            it[completed] = done
                            it[total] = size
                            it[updated] = updatedAt
                        }
                    }
                }
                changed
            }
        } catch (ex: ExposedSQLException) {
            if (expected != null || ex.sqlState !in setOf("23505", "23000") || load(key) == null) throw ex
            return false
        }
    }

    override suspend fun list(account: String, kind: RecordKind, page: PageRequest): PageResult<SubmissionIndex> {
        initialize()
        return suspendMultiTransaction(databaseName) {
            with(SubmissionIndexTable) {
                val query = selectAll().where {
                    (session eq sessionId) and (this@with.account eq account) and (this@with.kind eq kind)
                }
                val count = query.count()
                val values = query.orderBy(updated to SortOrder.DESC, record to SortOrder.ASC)
                    .limit(page.size).offset((page.number - 1L) * page.size).map {
                        SubmissionIndex(account, kind, it[identifier], it[title], it[completed], it[total], it[updated])
                    }
                PageResult(values, page, count)
            }
        }
    }

    private fun matches(key: String) = (SubmissionTable.session eq sessionId) and (SubmissionTable.id eq key)
}

private object SubmissionTable : Table("bili_api_submission") {
    val session = varchar("session_id", 128)
    val id = varchar("record_id", 64)
    val revision = varchar("revision", 36)
    val payload = text("payload")
    override val primaryKey = PrimaryKey(session, id)
}

private object SubmissionIndexTable : Table("bili_api_submission_index") {
    val session = varchar("session_id", 128)
    val record = varchar("record_id", 64)
    val account = varchar("account", 64)
    val kind = enumerationByName<RecordKind>("record_kind", 16)
    val identifier = text("identifier")
    val title = text("title")
    val completed = integer("completed")
    val total = integer("total")
    val updated = long("updated_at")
    override val primaryKey = PrimaryKey(session, record)

    init {
        index(false, session, account, kind, updated)
    }
}
