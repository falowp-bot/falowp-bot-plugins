package com.blr19c.falowp.bot.plugins.bili.plugin.storage

import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.*
import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*

/**
 * 每个UP单独保存订阅和进度,推送按接收方入队
 */
internal class BiliStore(private val databaseName: String?) {
    private val mutex = Mutex()
    private var initialized = false

    private suspend fun <T> transaction(block: () -> T): T {
        mutex.withLock {
            if (!initialized) {
                suspendMultiTransaction(databaseName) { SchemaUtils.create(Authors, Deliveries) }
                initialized = true
            }
        }
        return suspendMultiTransaction(databaseName) { block() }
    }

    suspend fun authors(): List<AuthorState> = transaction {
        Authors.selectAll().map { Json.readObj<AuthorState>(it[Authors.payload]) }
    }

    suspend fun author(uid: String): AuthorState? = transaction {
        Authors.selectAll().where { Authors.uid eq uid }.singleOrNull()
            ?.let { Json.readObj<AuthorState>(it[Authors.payload]) }
    }

    /**
     * 订阅发生变化时清除已取消的投递,最后一个接收方取消后删除进度
     */
    suspend fun subscribe(previous: AuthorState?, author: AuthorState, target: SubscriptionTarget): Unit = transaction {
        val subscription = author.subscriptions.find { it.target == target }
        val cancelled = DeliveryType.entries.filter { subscription?.accepts(it) != true }
        check(save(previous, author)) { "B站订阅进度已变更,请重试" }
        if (cancelled.isNotEmpty()) {
            Deliveries.deleteWhere {
                (uid eq author.uid) and (recipient eq Json.toJsonString(target)) and (kind inList cancelled)
            }
        }
    }

    /**
     * 拉取期间订阅已变更时放弃本次结果,下一轮重新检查
     */
    suspend fun record(
        previous: AuthorState,
        author: AuthorState,
        deliveries: List<BiliDelivery>,
        limit: Int
    ): Boolean =
        transaction {
            if (previous == author && deliveries.isEmpty()) return@transaction false
            if (!save(previous, author)) return@transaction false
            if (deliveries.isNotEmpty()) {
                check(Deliveries.selectAll().count() + deliveries.size <= limit) { "B站待投递队列已满" }
                Deliveries.batchInsert(deliveries) { (val uid, val target, val type, val card, val id, val createdAt) ->
                    this[Deliveries.id] = id
                    this[Deliveries.uid] = uid
                    this[Deliveries.recipient] = Json.toJsonString(target)
                    this[Deliveries.kind] = type
                    this[Deliveries.card] = Json.toJsonString(card)
                    this[Deliveries.created] = createdAt
                }
            }
            true
        }

    private fun save(previous: AuthorState?, author: AuthorState): Boolean {
        val row = Authors.selectAll().where { Authors.uid eq author.uid }.forUpdate().singleOrNull()
        val current = row?.let { Json.readObj<AuthorState>(it[Authors.payload]) }
        if (current != previous) return false
        when {
            author.subscriptions.isEmpty() -> Authors.deleteWhere { uid eq author.uid }
            current == null -> Authors.insert {
                it[uid] = author.uid
                it[payload] = Json.toJsonString(author)
            }

            else -> Authors.update({ Authors.uid eq author.uid }) { it[payload] = Json.toJsonString(author) }
        }
        return true
    }

    suspend fun due(types: List<DeliveryType>, retentionDays: Long): List<BiliDelivery> = transaction {
        val now = System.currentTimeMillis()
        Deliveries.deleteWhere { created less now - retentionDays * 86_400_000 }
        Deliveries.selectAll().where {
            (Deliveries.kind inList types) and (Deliveries.failed eq false) and (Deliveries.nextAttempt lessEq now)
        }.orderBy(Deliveries.created).limit(50).map { row ->
            BiliDelivery(
                row[Deliveries.uid], Json.readObj(row[Deliveries.recipient]), row[Deliveries.kind],
                Json.readObj(row[Deliveries.card]), row[Deliveries.id], row[Deliveries.attempts],
                row[Deliveries.nextAttempt], row[Deliveries.failed], row[Deliveries.created]
            )
        }
    }

    suspend fun pending(id: String): Boolean = transaction {
        !Deliveries.selectAll().where { Deliveries.id eq id }.empty()
    }

    suspend fun delivered(id: String) = transaction {
        Deliveries.deleteWhere { Deliveries.id eq id }
    }

    suspend fun failed(delivery: BiliDelivery, maxAttempts: Int) = transaction {
        val count = delivery.attempts + 1
        Deliveries.update({ Deliveries.id eq delivery.id }) {
            it[attempts] = count
            it[failed] = count >= maxAttempts
            it[nextAttempt] = System.currentTimeMillis() + minOf(3_600_000, 15_000L * (1L shl minOf(count, 8)))
        }
    }

    suspend fun retry(target: SubscriptionTarget): Int = transaction {
        Deliveries.update({ (Deliveries.recipient eq Json.toJsonString(target)) and (Deliveries.failed eq true) }) {
            it[attempts] = 0
            it[failed] = false
            it[nextAttempt] = 0
        }
    }

    suspend fun count(failed: Boolean): Long = transaction {
        Deliveries.selectAll().where { Deliveries.failed eq failed }.count()
    }
}

private object Authors : Table("bili_plugin_author") {
    val uid = varchar("uid", 20)
    val payload = largeText("payload")
    override val primaryKey = PrimaryKey(uid)
}

private object Deliveries : Table("bili_plugin_delivery") {
    val id = varchar("id", 36)
    val uid = varchar("uid", 20).index()
    val recipient = text("recipient")
    val kind = enumerationByName<DeliveryType>("kind", 16)
    val card = text("card")
    val created = long("created")
    val attempts = integer("attempts").default(0)
    val nextAttempt = long("next_attempt").default(0)
    val failed = bool("failed").default(false)
    override val primaryKey = PrimaryKey(id)

    init {
        index(false, failed, nextAttempt)
    }
}
