package com.blr19c.falowp.bot.adapter.qqnative.ui.http

/**
 * 管理端请求头，上传附件和普通聊天操作使用同一账号标识
 */
internal object ConsoleHeaders {
    const val UI = "X-Falowp-UI"
    const val FETCH_SITE = "Sec-Fetch-Site"
    const val ACCOUNT = "X-QQ-Account"
    const val KIND = "X-QQ-Kind"
    const val TARGET = "X-QQ-Target"
    const val TYPE = "X-QQ-Type"
    const val NAME = "X-QQ-Name"
}
