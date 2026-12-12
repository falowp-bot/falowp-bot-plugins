package com.blr19c.falowp.bot.plugins.bili.plugin.event

import com.blr19c.falowp.bot.plugins.bili.api.live.BiliRoomInfo
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.plugin.Plugin

/**
 * UP 主开播时触发
 */
data class BiliLiveStartEvent(
    val roomInfo: BiliRoomInfo,
    override val source: ReceiveMessage.Source = ReceiveMessage.Source.system(),
    override val actor: ReceiveMessage.User = ReceiveMessage.User.empty(),
) : Plugin.Listener.Event
