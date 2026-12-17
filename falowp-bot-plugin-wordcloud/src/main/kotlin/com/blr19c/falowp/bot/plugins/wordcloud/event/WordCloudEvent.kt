package com.blr19c.falowp.bot.plugins.wordcloud.event

import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.systemDate
import java.time.LocalDate

/**
 * 发送词云事件
 *
 * @param date 统计日期，默认按系统定时任务的时区取当天
 */
data class WordCloudEvent(val date: LocalDate = systemDate()) : Plugin.Listener.Event {
    override val source = ReceiveMessage.Source.system()
    override val actor = ReceiveMessage.User.empty()
}
