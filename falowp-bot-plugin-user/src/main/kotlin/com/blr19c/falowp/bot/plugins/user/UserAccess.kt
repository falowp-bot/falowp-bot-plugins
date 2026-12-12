package com.blr19c.falowp.bot.plugins.user

import com.blr19c.falowp.bot.plugins.user.hook.NoAuthorizationHook
import com.blr19c.falowp.bot.plugins.user.model.UserIdentity
import com.blr19c.falowp.bot.plugins.user.service.UserBanRepository
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.listener.hooks.EventPluginExecutionHook
import com.blr19c.falowp.bot.system.listener.hooks.MessagePluginExecutionHook
import com.blr19c.falowp.bot.system.listener.hooks.ReceiveMessageHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.hook.withPluginHook
import com.blr19c.falowp.bot.system.plugin.message.message

/**
 * 会话用户管理，权限以适配器当前提供的角色为准
 */
@Suppress("unused")
@Plugin(
    name = "用户管理",
    tag = "权限",
    desc = """
        <p>ban @用户 禁用当前会话中的用户</p>
        <p>unban @用户 解除禁用</p>
        <p>仅限机器人超级管理员，可同时指定多个用户</p>
    """
)
class UserAccess {

    /**
     * 在用户同步和消息分发前检查禁用状态
     */
    private val receive = beforeHook<ReceiveMessageHook>(order = Int.MIN_VALUE) { (val receiveMessage) ->
        if (receiveMessage.isBanned()) terminate()
    }

    /**
     * 事件的触发人与原消息发送者可能不同
     */
    private val event = beforeHook<EventPluginExecutionHook>(order = Int.MIN_VALUE) { (val event) ->
        val message = botApi().receiveMessage.copy(sender = event.actor, source = event.source)
        if (message.isBanned()) terminate()
    }

    /**
     * system在匹配消息时校验权限，直接调用执行钩子的插件也需要校验
     */
    private val permission = beforeHook<MessagePluginExecutionHook>(order = Int.MIN_VALUE) { hook ->
        (val receiveMessage, val register) = hook
        val required = register.match.auth ?: return@beforeHook
        if (receiveMessage.sender.auth.code >= required.code) return@beforeHook
        terminate()
        val bot = botApi()
        withPluginHook(bot, NoAuthorizationHook(hook)) {
            bot.sendReply("你还没有权限操作此功能")
        }
    }

    private val ban = message(Regex("ban"), auth = ApiAuth.ADMINISTRATOR) {
        updateBans(true)
    }

    private val unban = message(Regex("unban"), auth = ApiAuth.ADMINISTRATOR) {
        updateBans(false)
    }

    /**
     * 跳过系统来源、机器人自身和超级管理员
     */
    private suspend fun ReceiveMessage.isBanned(): Boolean {
        if (sender.id == self.id || sender.auth == ApiAuth.ADMINISTRATOR) return false
        val identity = userIdentityOrNull() ?: return false
        val conversation = userConversationOrNull() ?: return false
        return Users.isBanned(identity, conversation)
    }

    /**
     * 只反馈实际变更的用户，重复操作不会覆盖原禁用记录
     */
    private suspend fun BotApi.updateBans(banned: Boolean) {
        val conversation = receiveMessage.userConversationOrNull() ?: return sendReply("当前来源不支持用户管理")
        val operator = receiveMessage.userIdentityOrNull() ?: return sendReply("无法确定操作人")
        val targets = receiveMessage.content.at.filter { (val id, val auth) ->
            id.isNotBlank() && id.length <= 128 && id != receiveMessage.self.id &&
                    (!banned || (id != operator.platformUserId && auth != ApiAuth.ADMINISTRATOR))
        }.distinctBy { it.id }
        if (targets.isEmpty()) return sendReply(if (banned) "请@可以禁用的用户" else "请@要解除禁用的用户")
        val identities = targets.map { UserIdentity(conversation.adapterId, it.id) }
        val changed = UserBanRepository.update(conversation, operator, identities, banned)
        if (changed.isEmpty()) return sendReply(if (banned) "指定用户已被禁用" else "指定用户未被禁用")
        val names = targets.associate { (val id, val nickname) -> id to nickname.ifBlank { id } }
        val action = if (banned) "已禁用" else "已解除禁用"
        sendReply(action + changed.joinToString("、") { names.getValue(it) }, reference = true)
    }

    init {
        receive.register()
        event.register()
        permission.register()
        ban.register()
        unban.register()
    }
}
