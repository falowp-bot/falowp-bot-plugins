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
            steps("在 UP 主的个人主页找到 UID。", "请管理员把示例中的数字换成 UID，在目标会话发送指令。")
            code("B站订阅 123456")
            val types = when {
                dynamicEnabled && liveEnabled -> "默认全部订阅。只订一种时，在 UID 后加空格和「动态」或「直播」。"
                dynamicEnabled -> "当前仅推送新动态。"
                else -> "当前仅订阅直播，开播和下播时都会提醒。"
            }
            text(types)
        }
    }
    section("常用指令") {
        table("指令", "用途", "权限") {
            row("查看B站订阅", "查看订阅列表", "所有成员")
            row("删除B站订阅 UID", "取消指定订阅", "管理员")
            if (subscriptionsEnabled) row("重试B站推送", "重试失败的推送", "管理员")
        }
    }
    if (summaryEnabled) note("分享哔哩哔哩视频卡片，机器人会尝试获取视频摘要。")
    section("账号管理 · 超级管理员") {
        grid {
            card("B站登录") { text("私聊机器人，使用哔哩哔哩客户端扫码登录。") }
            card("B站状态", HelpTone.INFO) { text("查看登录状态、订阅数量和待处理的推送。") }
        }
    }
    if (subscriptionsEnabled) note("订阅后只推送新消息，不补发历史内容。")
}
