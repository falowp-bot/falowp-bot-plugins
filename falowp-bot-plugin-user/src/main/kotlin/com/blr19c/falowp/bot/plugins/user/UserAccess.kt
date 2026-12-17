package com.blr19c.falowp.bot.plugins.user

import com.blr19c.falowp.bot.plugins.user.capability.*
import com.blr19c.falowp.bot.plugins.user.hook.NoAuthorizationHook
import com.blr19c.falowp.bot.plugins.user.model.UserIdentity
import com.blr19c.falowp.bot.plugins.user.service.UserBanRepository
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.listener.hooks.EventPluginExecutionHook
import com.blr19c.falowp.bot.system.listener.hooks.MessagePluginExecutionHook
import com.blr19c.falowp.bot.system.listener.hooks.ReceiveMessageHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.hook.withPluginHook
import com.blr19c.falowp.bot.system.plugin.message.message

/**
 * 会话用户管理，权限以适配器当前提供的角色为准
 */
@Plugin(
    name = "用户管理",
    tag = "权限",
    desc = "管理当前会话中可以使用机器人的用户",
    helpRegex = """(?i)(?:un)?ban|禁用用户|解除禁用|用户权限"""
)
class UserAccess : UserCapabilities(), HelpProvider {
    override val help = help(accent = 0x475AC4) {
        hero("用户管理", "控制当前会话中谁可以使用机器人")
        badges("机器人超级管理员", "仅当前会话")
        section("管理指令") {
            item("ban @用户", "停止响应指定用户的消息和事件。")
            item("unban @用户", "解除本会话中的禁用。")
        }
        note("使用 @ 选择用户，可一次选择多人。不能禁用自己、机器人或其他超级管理员。")
    }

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
        UserAuthorization.register()
    }
}
