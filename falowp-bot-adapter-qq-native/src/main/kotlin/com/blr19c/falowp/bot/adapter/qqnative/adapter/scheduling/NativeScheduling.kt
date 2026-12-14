package com.blr19c.falowp.bot.adapter.qqnative.adapter.scheduling

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.message.NativeMessages
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.scheduling.api.SchedulingBotApiSupport
import kotlin.reflect.KClass

/**
 * 为定时任务提供当前 QQ 账号信息，供框架构建 BotApi 上下文
 */
internal object NativeScheduling : SchedulingBotApiSupport {
    override fun adapterId(): String = QQNativeApplication::class.java.name

    override fun botId(): String? {
        (val phase, val accountId) = QQNativeApplication.client.status
        return accountId?.takeIf { phase == QQNativeSessionPhase.ONLINE }
    }

    override suspend fun supportReceive(receiveId: String): Boolean {
        val client = QQNativeApplication.client
        val account = botId() ?: return false
        return client.account(account).contacts.contains(receiveId)
    }

    override suspend fun bot(receiveId: String, originalClass: KClass<*>): BotApi {
        val client = QQNativeApplication.client
        val account = client.account(checkNotNull(botId()) { "QQ Native 账号不在线" })
        val group = account.contacts.groups().any { it.id == receiveId }
        val empty = ReceiveMessage.empty()
        return QQNativeBotApi(
            empty.copy(
                source = empty.source.copy(
                    id = receiveId,
                    type = if (group) SourceTypeEnum.GROUP else SourceTypeEnum.PRIVATE
                ),
                sender = if (group) empty.sender else empty.sender.copy(id = receiveId),
                self = NativeMessages.self(account),
                adapter = ReceiveMessage.Adapter("QQNative", Unit)
            ), originalClass, account
        )
    }
}
