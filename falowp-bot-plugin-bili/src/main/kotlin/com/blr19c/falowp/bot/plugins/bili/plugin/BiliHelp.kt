package com.blr19c.falowp.bot.plugins.bili.plugin

import com.blr19c.falowp.bot.system.plugin.help.HelpTone
import com.blr19c.falowp.bot.system.plugin.help.help

/**
 * 使用与已注册消息和定时任务相同的配置生成帮助
 */
internal fun BiliPluginConfig.helpContent() = help(accent = 0xCC376E) {
    val subtitle = if (subscriptionsEnabled) "在当前会话接收 UP 主的最新消息" else "管理账号和已有订阅"
    hero("B 站订阅", subtitle, label = "BILIBILI", image = "help/live.svg")
    val features = buildList {
        if (dynamicEnabled) add("动态更新")
        if (liveEnabled) {
            add("开播提醒")
            add("下播提醒")
        }
        if (summaryEnabled) add("视频摘要")
    }
    badges(*features.toTypedArray())
    if (subscriptionsEnabled) {
        section("快速订阅") {
            steps("打开 UP 主的个人主页，复制 UID", "请管理员把下方的数字换成 UID，在想接收推送的会话里发送")
            code("B站订阅 123456")
            val types = when {
                dynamicEnabled && liveEnabled -> "默认同时订阅动态和直播，只想订一种就在 UID 后加一个空格，再写「动态」或「直播」"
                dynamicEnabled -> "目前只推送新动态"
                else -> "目前只推送直播提醒，开播和下播都会通知"
            }
            text(types)
        }
    }
    section("常用指令") {
        table("指令", "用途", "权限") {
            row("查看B站订阅", "查看订阅列表", "所有成员")
            row("删除B站订阅 UID", "取消指定订阅", "管理员")
        }
    }
    if (summaryEnabled) note("分享 B 站视频卡片时，如果有 AI 总结，就会一起发来")
    section("账号管理 · 超级管理员") {
        grid {
            card("B站登录") { text("私聊机器人发送指令，再用哔哩哔哩 App 扫码确认") }
            card("B站状态", HelpTone.INFO) { text("查看登录账号、订阅数量和待处理的推送") }
        }
    }
    if (subscriptionsEnabled) note("订阅从现在开始，过往内容不会补发")
}
