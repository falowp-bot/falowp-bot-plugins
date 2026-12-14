package com.blr19c.falowp.bot.adapter.tg.capability

import com.blr19c.falowp.bot.adapter.tg.api.*
import com.blr19c.falowp.bot.adapter.tg.runtime.TelegramSession
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity

/**
 * 当前会话的按钮、投票和话题
 */
internal class TelegramInteractionCapabilities(session: TelegramSession) : TelegramCapabilityGroup(session) {
    @Capability(id = "tg.message.sendButtons", name = "发送按钮消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendButtons(
        @CapabilityParam("消息正文") text: String,
        @CapabilityParam("按行排列的回调或链接按钮") buttons: List<List<TelegramButton>>
    ): Long = sendTelegram {
        text.checkLength(TEXT_LIMIT, "文本")
        text(text)
        keyboard(TelegramKeyboard.Inline(buttons))
    }.last()

    @Capability(id = "tg.message.sendKeyboard", name = "发送回复键盘", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendKeyboard(
        @CapabilityParam("消息正文") text: String,
        @CapabilityParam("按行排列的按钮文字，空数组收起键盘") rows: List<List<String>>,
        @CapabilityParam("自适应高度") resize: Boolean = true,
        @CapabilityParam("使用后隐藏") oneTime: Boolean = false
    ): Long = sendTelegram {
        text.checkLength(TEXT_LIMIT, "文本")
        text(text)
        keyboard(if (rows.isEmpty()) TelegramKeyboard.Remove else TelegramKeyboard.Reply(rows, resize, oneTime))
    }.last()

    @Capability(id = "tg.message.sendFormatted", name = "发送格式化文本", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendFormatted(
        @CapabilityParam("格式化文本") text: String,
        @CapabilityParam("解析模式") format: TelegramFormat
    ): Long = sendTelegram {
        when (format) {
            TelegramFormat.HTML -> html(text)
            TelegramFormat.MARKDOWN_V2 -> markdown(text)
        }
    }.first()

    @Capability(id = "tg.message.sendRich", name = "发送富消息", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendRich(
        @CapabilityParam("富消息正文") content: String,
        @CapabilityParam("是否使用 Markdown，默认使用 HTML") markdown: Boolean = false
    ): Long = sendTelegram { rich(content, markdown) }.first()

    @Capability(id = "tg.message.sendCustomEmoji", name = "发送自定义表情", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.sendCustomEmoji(
        @CapabilityParam("自定义表情 ID") id: String,
        @CapabilityParam("回退表情") fallback: String
    ): Long = sendTelegram { customEmoji(id, fallback) }.first()

    @Capability(id = "tg.message.editButtons", name = "更新消息按钮", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.editButtons(
        @CapabilityParam("消息 ID") messageId: Long,
        @CapabilityParam("按行排列的回调或链接按钮，空数组移除全部按钮") buttons: List<List<TelegramButton>>
    ): Long = telegram { editMessageButtons(it.chatId, messageId.positiveId(), buttons).id }

    @Capability(id = "tg.poll.create", name = "发起投票", desc = "在当前会话发起普通投票，默认匿名单选", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.createPoll(
        @CapabilityParam("投票问题") question: String,
        @CapabilityParam("投票选项") options: List<String>,
        @CapabilityParam("是否匿名") anonymous: Boolean = true,
        @CapabilityParam("是否多选") multiple: Boolean = false
    ): Long = sendTelegram { poll(question, options, anonymous, multiple) }.first()

    @Capability(id = "tg.poll.stop", name = "结束投票", desc = "结束机器人发起的投票并获取最终统计", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.stopPoll(@CapabilityParam("投票消息 ID") messageId: Long): PollResult = telegram { target ->
        val poll = stopPoll(target.chatId, messageId.positiveId())
        val options = poll.path("options").values().map {
            PollOption(it.path("text").asString(), it.path("voter_count").asLong())
        }
        PollResult(poll.path("total_voter_count").asLong(), options)
    }

    @Capability(id = "tg.topic.create", name = "创建话题", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.createTopic(@CapabilityParam("话题名称") name: String): Long =
        telegram { createForumTopic(it.chatId, name).id }

    @Capability(id = "tg.topic.rename", name = "重命名话题", auth = ApiAuth.ADMINISTRATOR)
    suspend fun CapabilityContext.renameTopic(
        @CapabilityParam("话题 ID") threadId: Long,
        @CapabilityParam("新的话题名称") name: String
    ): Boolean = telegram { editForumTopic(it.chatId, threadId.positiveId(), name) }

    @Capability(id = "tg.bot.commands", name = "命令菜单", desc = "查询当前机器人指定语言的默认菜单", readOnly = true)
    suspend fun CapabilityContext.commands(@CapabilityParam(LANGUAGE) language: String? = null): List<TelegramCommand> =
        telegram { getMyCommands(languageCode(language)) }

    data class PollResult(
        @param:CapabilityParam("投票总人数") val voters: Long,
        @param:CapabilityParam("各选项结果") val options: List<PollOption>
    )

    data class PollOption(
        @param:CapabilityParam("选项内容") val text: String,
        @param:CapabilityParam("票数") val votes: Long
    )
}

/**
 * 修改机器人全局设置要求不受会话限制的服务身份，不能沿用收到消息时的上下文
 */
internal class TelegramAccountCapabilities(session: TelegramSession) : TelegramCapabilityGroup(session) {
    override fun permits(context: CapabilityContext, chatId: Long): Boolean {
        return context.identity.type == CapabilityIdentity.Type.SERVICE && context.allowedTargets == null &&
                context.target != null && context.message == null
    }

    @Capability(
        id = "tg.bot.setCommands", name = "更新命令菜单", desc = "替换机器人默认菜单，仅限未受会话范围限制的管理员服务",
        auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun CapabilityContext.setCommands(
        @CapabilityParam("菜单命令列表，空数组清除菜单") commands: List<TelegramCommand>,
        @CapabilityParam(LANGUAGE) language: String? = null
    ): Boolean = telegram { setMyCommands(commands, languageCode(language)) }
}

private const val LANGUAGE = "两位小写语言代码，省略表示默认语言"

private fun languageCode(language: String?): String? {
    if (language == null) return null
    require(language.length == 2 && language.all { it in 'a'..'z' }) { "语言代码必须为两位小写字母" }
    return language
}
