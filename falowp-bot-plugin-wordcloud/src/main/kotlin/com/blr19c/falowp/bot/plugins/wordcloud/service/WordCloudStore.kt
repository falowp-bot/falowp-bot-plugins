package com.blr19c.falowp.bot.plugins.wordcloud.service

import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.javatime.date
import java.time.LocalDate

/**
 * 独立的新表保存完整会话信息，旧表不迁移、不删除
 */
internal class WordCloudStore {

    private val initialization = Mutex()
    private var ready = false

    /**
     * 隔离后的用户消息及接收日期
     */
    private object Messages : Table("word_cloud_message_v2") {

        /**
         * 消息游标
         */
        val id = long("id").autoIncrement()

        /**
         * 消息去重键
         */
        val key = varchar("message_key", 64).uniqueIndex()

        /**
         * 完整会话键
         */
        val session = varchar("session_key", 64)

        /**
         * 适配器运行标识
         */
        val adapter = varchar("adapter_id", 128)

        /**
         * 机器人账号
         */
        val bot = varchar("bot_id", 128)

        /**
         * 群聊或私聊来源标识
         */
        val sourceId = varchar("source_id", 128)

        /**
         * 会话类型
         */
        val type = varchar("source_type", 16)

        /**
         * 接收日期
         */
        val day = date("record_date")

        /**
         * 消息文本
         */
        val body = text("body")
        override val primaryKey = PrimaryKey(id)
        init {
            index(false, day, session, id)
        }
    }

    /**
     * 每个会话每天成功发送的记录
     */
    private object Sent : Table("word_cloud_delivery_v2") {

        /**
         * 完整会话键
         */
        val session = varchar("session_key", 64)

        /**
         * 接收日期
         */
        val day = date("record_date").index()
        override val primaryKey = PrimaryKey(session, day)
    }

    /**
     * 使用插件管理的数据源执行协程事务
     */
    private suspend fun <T> transaction(block: suspend JdbcTransaction.() -> T): T {
        return suspendMultiTransaction(statement = block)
    }

    /**
     * 首次使用时创建新表，建表事务与业务写入事务分离
     */
    suspend fun initialize() {
        initialization.withLock {
            if (ready) return
            transaction {
                SchemaUtils.create(Messages, Sent)
            }
            ready = true
        }
    }

    /**
     * 单批事务及消息唯一键保证重试不会重复记录
     */
    suspend fun append(records: List<WordCloudRecord>) {
        if (records.isEmpty()) return
        initialize()
        transaction {
            val uniqueRecords = records.distinctBy { it.key }
            val keys = uniqueRecords.map { it.key }
            val existing = Messages.select(Messages.key)
                .where { Messages.key inList keys }
                .map { it[Messages.key] }
                .toSet()
            val pending = uniqueRecords.filterNot { it.key in existing }
            Messages.batchInsert(pending, shouldReturnGeneratedValues = false) { record ->
                this[Messages.key] = record.key
                this[Messages.session] = record.session.key
                this[Messages.adapter] = record.session.adapter
                this[Messages.bot] = record.session.bot
                this[Messages.sourceId] = record.session.source
                this[Messages.type] = record.session.type.name
                this[Messages.day] = record.date
                this[Messages.body] = record.text
            }
        }
    }

    /**
     * 会话游标分页，避免一次载入所有群聊
     */
    suspend fun sessions(day: LocalDate, after: String, limit: Int): List<WordCloudSession> {
        initialize()
        return transaction {
            Messages.select(Messages.session, Messages.adapter, Messages.bot, Messages.sourceId, Messages.type)
                .where { (Messages.day eq day) and (Messages.session greater after) }
                .withDistinct()
                .orderBy(Messages.session)
                .limit(limit)
                .map {
                    WordCloudSession(
                        it[Messages.adapter],
                        it[Messages.bot],
                        it[Messages.sourceId],
                        SourceTypeEnum.valueOf(it[Messages.type])
                    )
                }
        }
    }

    /**
     * 固定读取上界，生成期间的新消息不计入本次词云
     */
    suspend fun upperBound(session: WordCloudSession, day: LocalDate): Long = transaction {
        Messages.select(Messages.id).where { (Messages.session eq session.key) and (Messages.day eq day) }
            .orderBy(Messages.id, SortOrder.DESC).limit(1).singleOrNull()?.get(Messages.id) ?: 0L
    }

    /**
     * 按消息游标读取一页，不使用随数据量增长的偏移量分页
     */
    suspend fun page(
        session: WordCloudSession,
        day: LocalDate,
        after: Long,
        upper: Long,
        limit: Int
    ): List<WordCloudRow> = transaction {
        Messages.select(Messages.id, Messages.body).where {
            (Messages.session eq session.key) and (Messages.day eq day) and (Messages.id greater after) and (Messages.id lessEq upper)
        }
            .orderBy(Messages.id)
            .limit(limit)
            .map { WordCloudRow(it[Messages.id], it[Messages.body]) }
    }

    /**
     * 判断会话在指定日期是否已经发送成功
     */
    suspend fun wasSent(session: WordCloudSession, day: LocalDate): Boolean = transaction {
        !Sent.selectAll().where { (Sent.session eq session.key) and (Sent.day eq day) }.empty()
    }

    /**
     * 发送成功后保存记录，避免再次触发时重复发送
     * 平台发送与数据库提交无法组成同一事务，进程在两者之间退出时仍可能重发
     */
    suspend fun markSent(session: WordCloudSession, day: LocalDate) {
        transaction {
            val exists = !Sent.selectAll()
                .where { (Sent.session eq session.key) and (Sent.day eq day) }
                .empty()
            if (!exists) {
                Sent.insert {
                    it[Sent.session] = session.key
                    it[Sent.day] = day
                }
            }
        }
    }

    /**
     * 小批量删除过期消息，每批独立提交以缩短锁定时间
     */
    suspend fun cleanup(before: LocalDate) {
        initialize()
        while (true) {
            val removed = transaction {
                val ids = Messages.select(Messages.id).where { Messages.day less before }.limit(1000).map { it[Messages.id] }
                if (ids.isNotEmpty()) Messages.deleteWhere { id inList ids }
                ids.size
            }
            if (removed < 1000) break
        }
        transaction { Sent.deleteWhere { day less before } }
    }
}
