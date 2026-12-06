package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

/**
 * 能力允许操作的范围
 */
internal enum class NativeCapabilityScope {
    /**
     * 当前会话及当前发起人
     */
    CONVERSATION,

    /**
     * 当前群聊
     */
    GROUP,

    /**
     * 登录账号，仅超级管理员可用
     */
    ACCOUNT
}
