package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.system.api.ApiAuth

/**
 * 将扩展方法注册到 system 能力目录
 *
 * @param id 能力标识，重载使用独立后缀
 * @param description 功能说明
 * @param auth 调用所需权限
 * @param scope 非超级管理员的会话范围
 * @param readOnly 是否只读取数据
 * @param parameters 参数说明，格式为名称=说明
 * @param defaults 取自当前消息的默认参数，格式为名称=source 或 sender
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class NativeCapability(
    val id: String,
    val description: String,
    val auth: ApiAuth,
    val scope: NativeCapabilityScope,
    val readOnly: Boolean = false,
    val parameters: Array<String> = [],
    val defaults: Array<String> = []
)
