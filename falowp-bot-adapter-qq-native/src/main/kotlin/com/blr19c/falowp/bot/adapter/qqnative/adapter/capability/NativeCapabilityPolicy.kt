package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

/**
 * QQ 扩展的会话范围与上下文默认值
 *
 * @param scope 非超级管理员的会话范围
 * @param defaults 取自当前消息的默认参数，格式为名称=source 或 sender
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class NativeCapabilityPolicy(
    val scope: NativeCapabilityScope,
    val defaults: Array<String> = []
)
