package com.blr19c.falowp.bot.adapter.qqnative.ui.chat

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.message.NativeMessages
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.system.api.ReceiveMessage

/**
 * 以当前在线账号创建管理台调用上下文
 */
internal fun QQNativeStatus.consoleApi(): QQNativeBotApi {
    check(phase == QQNativeSessionPhase.ONLINE)
    val account = QQNativeApplication.client.account(checkNotNull(accountId))
    val message = ReceiveMessage.empty().copy(
        self = NativeMessages.self(account), adapter = ReceiveMessage.Adapter("QQNative", Unit)
    )
    return QQNativeBotApi(message, QQNativeApplication::class, account)
}
