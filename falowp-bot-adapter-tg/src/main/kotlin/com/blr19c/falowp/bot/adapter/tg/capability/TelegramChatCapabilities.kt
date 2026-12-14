package com.blr19c.falowp.bot.adapter.tg.capability

import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.fasterxml.jackson.annotation.JsonValue
import java.time.Instant

/**
 * 群组和频道管理。管理员信息只返回身份和显示名称
 */
internal class TelegramChatCapabilities(session: TelegramSession) : TelegramCapabilityGroup(session) {
    override fun permits(context: CapabilityContext, chatId: Long) = chatId < 0

    @Capability(id = "tg.chat.memberCount", name = "成员数量", desc = "查询当前群组或频道的成员数量", readOnly = true)
    suspend fun CapabilityContext.memberCount(): Long = telegram { getChatMemberCount(it.chatId) }

    @Capability(id = "tg.chat.memberStatus", name = "成员身份", auth = ApiAuth.MANAGER, readOnly = true)
    suspend fun CapabilityContext.memberStatus(@CapabilityParam("成员 ID") userId: Long): String = telegram {
        getChatMember(it.chatId, userId.positiveId()).path("status").asString()
    }

    @Capability(id = "tg.chat.administrators", name = "管理员列表", auth = ApiAuth.MANAGER, readOnly = true)
    suspend fun CapabilityContext.administrators(): List<Administrator> = telegram { target ->
        getChatAdministrators(target.chatId).map {
            val user = it.path("user").decode<TelegramUser>()
            Administrator(user.id, user.displayName, it.path("status").asString())
        }
    }

    @Capability(id = "tg.chat.reviewJoinRequest", name = "审批入群申请", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.reviewJoinRequest(
        @CapabilityParam("申请人 ID") userId: Long,
        @CapabilityParam("是否批准") approve: Boolean
    ): Boolean = telegram { reviewJoinRequest(it.chatId, userId.positiveId(), approve) }

    @Capability(
        id = "tg.chat.ban", name = "封禁成员", desc = "临时封禁仅支持超级群和频道", auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun CapabilityContext.ban(
        @CapabilityParam("成员 ID") userId: Long,
        @CapabilityParam(DURATION) durationSeconds: Long
    ): Boolean = telegram {
        userId.positiveId()
        if (durationSeconds != 0L) {
            require(getChat(it.chatId).type in setOf("supergroup", "channel")) { "当前会话不支持临时封禁" }
        }
        banChatMember(it.chatId, userId, untilDate(durationSeconds))
    }

    @Capability(id = "tg.chat.unban", name = "解除封禁", desc = "仅解除已有封禁，不移除在群成员", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.unban(@CapabilityParam("成员 ID") userId: Long): Boolean =
        telegram { unbanChatMember(it.chatId, userId.positiveId()) }

    @Capability(
        id = "tg.chat.restrict", name = "限制成员权限", desc = "替换超级群成员的权限，未列出的权限将被关闭",
        auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun CapabilityContext.restrict(
        @CapabilityParam("成员 ID") userId: Long,
        @CapabilityParam(DURATION) durationSeconds: Long,
        @CapabilityParam("保留的权限，空数组表示全部限制") allowed: Set<Permission>
    ): Boolean = telegram { target ->
        val grants = Permission.entries.associate { it.key to (it in allowed) }
        restrictChatMember(target.chatId, userId.positiveId(), grants, untilDate(durationSeconds))
    }

    @Capability(id = "tg.chat.unrestrict", name = "解除成员限制", desc = "恢复超级群默认权限", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.unrestrict(@CapabilityParam("成员 ID") userId: Long): Boolean = telegram { target ->
        restrictChatMember(target.chatId, userId.positiveId(), Permission.entries.associate { it.key to true })
    }

    @Capability(id = "tg.topic.setClosed", name = "开关话题", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.setClosed(
        @CapabilityParam("话题 ID") threadId: Long,
        @CapabilityParam("是否关闭，传入 false 重新开放") closed: Boolean
    ): Boolean = telegram { setForumTopicClosed(it.chatId, threadId.positiveId(), closed) }

    /**
     * 平台将过短或过长的期限视为永久限制，预留网络和限流等待时间
     */
    private fun untilDate(seconds: Long): Long? {
        if (seconds == 0L) return null
        require(seconds in 120L..31_536_000L) { "临时限制必须为 120 至 31536000 秒" }
        return Instant.now().epochSecond + seconds
    }

    data class Administrator(
        @param:CapabilityParam("成员 ID") val userId: Long,
        @param:CapabilityParam("显示名称") val name: String,
        @param:CapabilityParam("管理员身份") val status: String
    )

    enum class Permission {
        SEND_MESSAGES, SEND_AUDIOS, SEND_DOCUMENTS, SEND_PHOTOS, SEND_VIDEOS, SEND_VIDEO_NOTES, SEND_VOICE_NOTES,
        SEND_POLLS, SEND_OTHER_MESSAGES, ADD_WEB_PAGE_PREVIEWS, REACT_TO_MESSAGES, EDIT_TAG, CHANGE_INFO,
        INVITE_USERS, PIN_MESSAGES, MANAGE_TOPICS;

        @get:JsonValue
        val key: String get() = "can_${name.lowercase()}"
    }

    private companion object {
        const val DURATION = "持续秒数，120 至 31536000，明确传入 0 表示永久"
    }
}
