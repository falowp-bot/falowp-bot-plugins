package com.blr19c.falowp.bot.plugins.user.service

import com.blr19c.falowp.bot.plugins.user.database.UserBanTable
import com.blr19c.falowp.bot.plugins.user.database.UserDatabase.transaction
import com.blr19c.falowp.bot.plugins.user.model.UserConversation
import com.blr19c.falowp.bot.plugins.user.model.UserIdentity
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import java.time.Instant

/**
 * 会话禁用记录，按会话和平台身份查询
 */
internal object UserBanRepository {

    suspend fun isBanned(identity: UserIdentity, conversation: UserConversation): Boolean {
        require(identity.adapterId == conversation.adapterId) { "用户与会话必须属于同一适配器" }
        return transaction {
            !UserBanTable.select(UserBanTable.identityKey).where {
                (UserBanTable.conversationKey eq conversation.key()) and (UserBanTable.identityKey eq identity.key())
            }.empty()
        }
    }

    /**
     * 批量更新当前会话的禁用状态，返回实际发生变更的平台用户标识
     */
    suspend fun update(
        conversation: UserConversation,
        operator: UserIdentity,
        targets: List<UserIdentity>,
        banned: Boolean
    ): List<String> {
        require(operator.adapterId == conversation.adapterId && targets.all { it.adapterId == conversation.adapterId })
        if (targets.isEmpty()) return emptyList()
        val key = conversation.key()
        val users = targets.associateBy { it.key() }
        return transaction {
            val existing = UserBanTable.select(UserBanTable.identityKey).where {
                (UserBanTable.conversationKey eq key) and (UserBanTable.identityKey inList users.keys)
            }.forUpdate().mapTo(mutableSetOf()) { it[UserBanTable.identityKey] }
            val changed = if (banned) users.filterKeys { it !in existing } else users.filterKeys { it in existing }
            if (changed.isEmpty()) return@transaction emptyList()
            if (banned) {
                val now = Instant.now()
                UserBanTable.batchInsert(changed.entries) { [identityKey, identity] ->
                    this[UserBanTable.conversationKey] = key
                    this[UserBanTable.identityKey] = identityKey
                    this[UserBanTable.adapterId] = conversation.adapterId
                    this[UserBanTable.botId] = conversation.botId
                    this[UserBanTable.sourceType] = conversation.sourceType.name
                    this[UserBanTable.sourceId] = conversation.sourceId
                    this[UserBanTable.platformUserId] = identity.platformUserId
                    this[UserBanTable.operatorId] = operator.platformUserId
                    this[UserBanTable.bannedAt] = now
                }
            } else {
                UserBanTable.deleteWhere { (conversationKey eq key) and (identityKey inList changed.keys) }
            }
            changed.values.map { it.platformUserId }
        }
    }
}
