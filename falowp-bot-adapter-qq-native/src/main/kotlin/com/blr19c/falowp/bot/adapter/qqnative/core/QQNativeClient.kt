package com.blr19c.falowp.bot.adapter.qqnative.core

import com.blr19c.falowp.bot.adapter.qqnative.core.contact.QQNativeContacts
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessage
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMessages
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeChatChanges
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeChats
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.NativeRequests
import com.blr19c.falowp.bot.adapter.qqnative.core.notice.QQNativeNotice
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.core.transport.WorkerProcess
import tools.jackson.databind.JsonNode

/**
 * 管理原生工作进程，向适配器提供消息、通知和登录状态
 */
class QQNativeClient internal constructor(
    onMessage: (QQNativeMessage, QQNativeAccount) -> Unit,
    onNotice: (QQNativeNotice, QQNativeAccount) -> Unit,
    needsNoticeDetails: (String) -> Boolean
) {
    /**
     * 独立使用时直接提供完整的通知资料
     */
    @Suppress("unused")
    constructor(
        onMessage: (QQNativeMessage, QQNativeAccount) -> Unit,
        onNotice: (QQNativeNotice, QQNativeAccount) -> Unit
    ) : this(onMessage, onNotice, { true })

    private val worker = WorkerProcess(onMessage, onNotice, needsNoticeDetails)

    /**
     * 当前消息连接和账号限制状态的快照
     */
    val status: QQNativeStatus get() = worker.snapshot()

    internal fun restartRevision(id: String) = worker.restartRevision(id)

    internal fun restart(id: String, revision: String) = worker.restart(id, revision)

    /**
     * 启动工作进程，登录及联系人初始化完成后调用 onReady
     *
     * @param onReady 会话可用时的回调，重连成功后会再次调用
     */
    fun start(onReady: () -> Unit = {}) = worker.start(onReady)

    /**
     * 获取绑定指定账号的操作入口；在线账号改变后，原入口的调用会失败
     */
    fun account(id: String): QQNativeAccount = worker.account(id)
}

/**
 * 绑定具体 QQ 账号的联系人、消息与扩展操作入口
 */
class QQNativeAccount internal constructor(
    val id: String,
    val contacts: QQNativeContacts,
    val messages: QQNativeMessages,
    val nickname: String,
    internal val chats: NativeChats,
    internal val diagnostics: NativeRequests,
    internal val changes: NativeChatChanges,
    internal val extensionCall: suspend (String, Map<String, Any?>) -> JsonNode
)
