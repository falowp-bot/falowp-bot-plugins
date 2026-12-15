package com.blr19c.falowp.bot.adapter.qqnative.adapter.notice

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeReaction
import com.blr19c.falowp.bot.adapter.qqnative.adapter.message.NativeMessages
import com.blr19c.falowp.bot.adapter.qqnative.adapter.notice.event.*
import com.blr19c.falowp.bot.adapter.qqnative.core.QQNativeAccount
import com.blr19c.falowp.bot.adapter.qqnative.core.notice.QQNativeNotice
import com.blr19c.falowp.bot.adapter.qqnative.core.notice.QQNativeNoticeDetail
import com.blr19c.falowp.bot.adapter.qqnative.core.notice.QQNativeNoticeUser
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.listener.events.*
import com.blr19c.falowp.bot.system.plugin.PluginBotApi
import com.blr19c.falowp.bot.system.plugin.event.EventManager
import kotlinx.coroutines.launch

/**
 * 原生回调与框架事件的映射只在适配器层维护，独立客户端默认返回完整资料
 */
internal fun needsNoticeDetails(kind: String): Boolean {
    val type = when (kind) {
        "groupAdmin" -> QQNativeGroupAdminEvent::class
        "groupMute" -> QQNativeGroupMuteEvent::class
        "groupCard" -> QQNativeGroupCardEvent::class
        "groupTitle" -> QQNativeGroupTitleEvent::class
        "groupEssence" -> QQNativeGroupEssenceEvent::class
        "groupFileUpload" -> QQNativeGroupFileUploadEvent::class
        "messageReaction" -> QQNativeMessageReactionEvent::class
        "inputStatus" -> QQNativeInputStatusEvent::class
        "profileLike" -> QQNativeProfileLikeEvent::class
        "nudge" -> NudgeEvent::class
        "join" -> GroupIncreaseEvent::class
        "leave" -> GroupDecreaseEvent::class
        "friendRequest" -> RequestAddFriendEvent::class
        "groupRequest" -> RequestJoinGroupEvent::class
        "withdraw" -> WithdrawMessageEvent::class
        else -> return true
    }
    return EventManager.hasSubscribers(type)
}

/**
 * 将原生通知转换为事件，保留未补全的用户 ID
 */
internal fun nativeNotice(notice: QQNativeNotice, account: QQNativeAccount) {
    val source = NativeMessages.source(notice.conversation)
    fun user(id: String, info: QQNativeNoticeUser?) = NativeMessages.user(id, info?.nickname ?: id, info?.role ?: 0)
    val actor = user(notice.actor, notice.actorInfo)
    val event = when (val detail = notice.detail) {
        is QQNativeNoticeDetail.GroupAdmin -> QQNativeGroupAdminEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.enabled
        )

        is QQNativeNoticeDetail.GroupMute -> QQNativeGroupMuteEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.duration
        )

        is QQNativeNoticeDetail.GroupCard -> QQNativeGroupCardEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.oldCard,
            detail.newCard
        )

        is QQNativeNoticeDetail.GroupTitle -> QQNativeGroupTitleEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.title
        )

        is QQNativeNoticeDetail.GroupEssence -> QQNativeGroupEssenceEvent(
            source,
            actor,
            detail.messageId,
            detail.sequence,
            user(detail.member, notice.memberInfo),
            detail.added,
            detail.message?.let { NativeMessages.decode(it, account) }
        )

        is QQNativeNoticeDetail.GroupFileUpload -> QQNativeGroupFileUploadEvent(
            source,
            actor,
            detail.fileId,
            detail.name,
            detail.size,
            detail.busId,
            detail.messageId,
            detail.resource
        )

        is QQNativeNoticeDetail.MessageReaction -> QQNativeMessageReactionEvent(
            source,
            actor,
            detail.messageId,
            detail.sequence,
            detail.reactions.map { (val emojiId, val count) -> QQNativeReaction(NativeMessages.emoji(emojiId), count) },
            detail.added,
            detail.message?.let { NativeMessages.decode(it, account) }
        )

        is QQNativeNoticeDetail.InputStatus -> QQNativeInputStatusEvent(source, actor, detail.status, detail.text)
        is QQNativeNoticeDetail.ProfileLike -> QQNativeProfileLikeEvent(source, actor, detail.count, detail.time)
        is QQNativeNoticeDetail.Nudge -> NudgeEvent(source, actor, user(detail.member, notice.memberInfo))
        is QQNativeNoticeDetail.Join -> GroupIncreaseEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.action
        )

        is QQNativeNoticeDetail.Leave -> GroupDecreaseEvent(
            source,
            actor,
            user(detail.member, notice.memberInfo),
            detail.action
        )

        is QQNativeNoticeDetail.FriendRequest -> RequestAddFriendEvent(source, actor, detail.comment, detail.flag)
        is QQNativeNoticeDetail.GroupRequest -> RequestJoinGroupEvent(
            source,
            actor,
            detail.comment,
            detail.flag,
            detail.action
        )

        is QQNativeNoticeDetail.Withdraw -> WithdrawMessageEvent(
            source,
            actor,
            NativeMessages.decode(detail.original, account)
        )
    }
    val api = QQNativeBotApi(
        ReceiveMessage.empty().copy(
            source = source, sender = actor, self = NativeMessages.self(account),
            adapter = ReceiveMessage.Adapter("QQNative", notice)
        ), QQNativeBotApi::class, account
    )
    api.launch { PluginBotApi(api).publishEvent(event) }
}
