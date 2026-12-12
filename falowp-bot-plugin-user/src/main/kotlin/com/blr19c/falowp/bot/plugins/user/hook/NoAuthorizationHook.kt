package com.blr19c.falowp.bot.plugins.user.hook

import com.blr19c.falowp.bot.system.listener.hooks.MessagePluginExecutionHook
import com.blr19c.falowp.bot.system.plugin.Plugin

/**
 * 直接执行消息钩子时权限不足，允许业务插件替换默认提示
 */
data class NoAuthorizationHook(val messagePluginExecutionHook: MessagePluginExecutionHook) : Plugin.Listener.Hook
