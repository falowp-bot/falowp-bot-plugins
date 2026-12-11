package com.blr19c.falowp.bot.plugins.user.service

import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import com.blr19c.falowp.bot.plugins.user.database.ConversationUserTable
import com.blr19c.falowp.bot.plugins.user.database.UserTable
import com.blr19c.falowp.bot.plugins.user.model.*
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import java.util.*

/**
 * 用户资料持久化，业务写入与首次建表使用独立事务
 */
internal class UserRepository {

    private val initialization = Mutex()
    private var initialized = false

    /**
     * 首次使用时初始化用户表和会话用户表
     */
    private suspend fun initialize() {
        initialization.withLock {
            if (initialized) return
            rawTransaction {
                SchemaUtils.create(UserTable, ConversationUserTable)
            }
            initialized = true
        }
    }

    /**
     * 使用插件管理的数据源执行协程事务
     */
    private suspend fun <T> rawTransaction(block: suspend JdbcTransaction.() -> T): T {
        return suspendMultiTransaction(statement = block)
    }

    /**
     * 在表初始化完成后执行数据库操作
     */
    private suspend fun <T> transaction(block: suspend JdbcTransaction.() -> T): T {
        initialize()
        return rawTransaction(block)
    }

    /**
     * 根据平台身份查询用户
     */
    suspend fun find(identity: UserIdentity): User? = transaction {
        UserTable.selectAll().where { UserTable.identityKey eq identity.key() }
            .singleOrNull()?.let(::user)
    }

    /**
     * 根据内部用户标识查询资料
     */
    suspend fun get(id: String): User? = transaction {
        UserTable.selectAll().where { UserTable.id eq id }.singleOrNull()?.let(::user)
    }

    /**
     * 一次查询多个平台身份，保持输入顺序并去除重复身份
     */
    suspend fun findAll(identities: List<UserIdentity>): List<User> {
        require(identities.size <= 200) { "批量查询不能超过200个身份" }
        if (identities.isEmpty()) return emptyList()
        val keys = identities.map { it.key() }.distinct()
        return transaction {
            val users = UserTable.selectAll().where { UserTable.identityKey inList keys }
                .associate { it[UserTable.identityKey] to user(it) }
            keys.mapNotNull { users[it] }
        }
    }

    /**
     * 按内部用户标识分页查询，可限制适配器范围
     */
    suspend fun users(adapterId: String?, after: String?, limit: Int): UserPage {
        validatePage(after, limit)
        require(adapterId == null || (adapterId.isNotBlank() && adapterId.length <= 128)) { "无效的适配器标识" }
        return transaction {
            val query = UserTable.selectAll().where { UserTable.id greater (after ?: "") }
            if (adapterId != null) {
                query.andWhere { UserTable.adapterId eq adapterId }
            }
            val rows = query.orderBy(UserTable.id).limit(limit + 1).map(::user)
            val page = rows.take(limit)
            UserPage(page, if (rows.size > limit) page.last().id else null)
        }
    }

    /**
     * 根据内部用户标识查询会话资料，完整会话键限制适配器及机器人范围
     */
    suspend fun conversationUser(id: String, conversation: UserConversation): ConversationUser? = transaction {
        (ConversationUserTable innerJoin UserTable).selectAll().where {
            (ConversationUserTable.conversationKey eq conversation.key()) and (ConversationUserTable.userId eq id)
        }.singleOrNull()?.let(::conversationUser)
    }

    /**
     * 查询指定会话中已观测的成员
     */
    suspend fun conversationUser(identity: UserIdentity, conversation: UserConversation): ConversationUser? =
        transaction {
            require(identity.adapterId == conversation.adapterId) { "用户与会话必须属于同一适配器" }
            (ConversationUserTable innerJoin UserTable).selectAll().where {
                (ConversationUserTable.conversationKey eq conversation.key()) and (UserTable.identityKey eq identity.key())
            }.singleOrNull()?.let(::conversationUser)
        }

    /**
     * 以内部用户标识为游标分页查询会话用户
     */
    suspend fun conversationUsers(conversation: UserConversation, after: String?, limit: Int): ConversationUserPage =
        transaction {
            validatePage(after, limit)
            val rows = (ConversationUserTable innerJoin UserTable).selectAll().where {
                (ConversationUserTable.conversationKey eq conversation.key()) and (ConversationUserTable.userId greater (after
                    ?: ""))
            }.orderBy(ConversationUserTable.userId).limit(limit + 1).map(::conversationUser)
            val page = rows.take(limit)
            ConversationUserPage(page, if (rows.size > limit) page.last().user.id else null)
        }

    /**
     * 原子保存用户及会话用户快照，空资料不覆盖已有值，较旧消息不回退最近资料
     */
    suspend fun observe(observation: UserObservation): ConversationUser = transaction {
        maxAttempts = 3
        val time = observation.time
        val identity = observation.identity
        val current = UserTable.selectAll().where { UserTable.identityKey eq identity.key() }
            .forUpdate().singleOrNull()
        val id = current?.get(UserTable.id) ?: UUID.randomUUID().toString()
        if (current == null) {
            UserTable.insert {
                it[UserTable.id] = id
                it[identityKey] = identity.key()
                it[adapterId] = identity.adapterId
                it[platformUserId] = identity.platformUserId
                it[nickname] = observation.nickname
                it[avatarUrl] = observation.avatarUrl
                it[firstSeen] = time
                it[lastActive] = time
            }
        } else if (time >= current[UserTable.lastActive]) {
            UserTable.update({ UserTable.id eq id }) {
                if (observation.nickname.isNotBlank()) it[nickname] = observation.nickname
                if (observation.avatarUrl != null) it[avatarUrl] = observation.avatarUrl
                it[lastActive] = time
            }
        }
        val conversation = observation.conversation
        val previous = ConversationUserTable.selectAll().where {
            (ConversationUserTable.conversationKey eq conversation.key()) and (ConversationUserTable.userId eq id)
        }.forUpdate().singleOrNull()
        if (previous == null) {
            ConversationUserTable.insert {
                it[conversationKey] = conversation.key()
                it[userId] = id
                it[adapterId] = conversation.adapterId
                it[botId] = conversation.botId
                it[sourceType] = conversation.sourceType.name
                it[sourceId] = conversation.sourceId
                it[nickname] = observation.nickname
                it[observedRole] = observation.role.name
                it[firstSeen] = time
                it[lastActive] = time
            }
        } else if (time >= previous[ConversationUserTable.lastActive]) {
            ConversationUserTable.update({ (ConversationUserTable.conversationKey eq conversation.key()) and (ConversationUserTable.userId eq id) }) {
                if (observation.nickname.isNotBlank()) it[nickname] = observation.nickname
                it[observedRole] = observation.role.name
                it[lastActive] = time
            }
        }
        (ConversationUserTable innerJoin UserTable).selectAll().where {
            (ConversationUserTable.conversationKey eq conversation.key()) and (ConversationUserTable.userId eq id)
        }.single().let(::conversationUser)
    }

    /**
     * 更新指定用户的资料，null 表示保持原值，空头像地址表示清除
     */
    suspend fun update(id: String, nickname: String?, avatarUrl: String?): User? = transaction {
        val current = UserTable.selectAll().where { UserTable.id eq id }.forUpdate().singleOrNull()
            ?: return@transaction null
        if (nickname == null && avatarUrl == null) return@transaction user(current)
        UserTable.update({ UserTable.id eq current[UserTable.id] }) {
            if (nickname != null) it[UserTable.nickname] = nickname
            if (avatarUrl != null) it[UserTable.avatarUrl] = avatarUrl.ifEmpty { null }
        }
        UserTable.selectAll().where { UserTable.id eq id }.single().let(::user)
    }

    /**
     * 校验分页大小和内部用户标识游标，拒绝截断或非标准UUID
     */
    private fun validatePage(after: String?, limit: Int) {
        require(limit in 1..200) { "每页条数必须在1到200之间" }
        if (after == null) return
        val parsed = runCatching { UUID.fromString(after).toString() }.getOrNull()
        require(parsed == after) { "无效的分页游标" }
    }

    /**
     * 将数据库记录转换为独立的用户资料
     */
    private fun user(row: ResultRow): User {
        return User(
            row[UserTable.id],
            UserIdentity(row[UserTable.adapterId], row[UserTable.platformUserId]),
            row[UserTable.nickname],
            row[UserTable.avatarUrl],
            row[UserTable.firstSeen],
            row[UserTable.lastActive]
        )
    }

    /**
     * 将关联查询结果转换为会话用户资料
     */
    private fun conversationUser(row: ResultRow): ConversationUser {
        return ConversationUser(
            user(row),
            UserConversation(
                row[ConversationUserTable.adapterId],
                row[ConversationUserTable.botId],
                SourceTypeEnum.valueOf(row[ConversationUserTable.sourceType]),
                row[ConversationUserTable.sourceId]
            ),
            row[ConversationUserTable.nickname],
            ApiAuth.valueOf(row[ConversationUserTable.observedRole]),
            row[ConversationUserTable.firstSeen],
            row[ConversationUserTable.lastActive]
        )
    }
}
