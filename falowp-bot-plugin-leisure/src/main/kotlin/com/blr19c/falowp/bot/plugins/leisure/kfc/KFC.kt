package com.blr19c.falowp.bot.plugins.leisure.kfc

import com.blr19c.falowp.bot.plugins.leisure.push.sendConfiguredGroups
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.json.safeString
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.help.HelpProvider
import com.blr19c.falowp.bot.system.plugin.help.help
import com.blr19c.falowp.bot.system.plugin.task.cronScheduling
import com.blr19c.falowp.bot.system.pluginConfig
import com.blr19c.falowp.bot.system.readPluginResource
import kotlin.random.Random
import tools.jackson.databind.node.ArrayNode

/**
 * 肯德基疯狂星期四
 */
@Plugin(
    name = "肯德基疯狂星期四",
    tag = "聊天",
    desc = "每周四中午推送一条疯狂星期四文案",
    helpRegex = """(?i)(?:肯德基|KFC)(?:\s*疯狂星期四)?|疯狂星期四|疯四"""
)
class KFC : HelpProvider {
    override val help = help(accent = 0xBF2334) {
        hero("疯狂星期四", "每周四 12:00 · 群聊推送")
        text("午饭时间，机器人会从文案库里随机挑一条疯狂星期四段子发到群里。")
        note("自动发送，无需输入指令。未指定推送群时，发送到机器人加入的全部群。")
    }

    private val kfc = cronScheduling("0 0 12 ? * THU") {
        val message = readPluginResource("kfc.json") {
            val jsonNode = Json.readJsonNode(it.readBytes().decodeToString()) as ArrayNode
            val randomIndex = Random.nextInt(jsonNode.size())
            jsonNode[randomIndex].safeString()
        }
        sendConfiguredGroups(SendMessage { text(message) }, pluginConfig("groups").toJsonNode())
    }

    init {
        kfc.register()
    }
}
