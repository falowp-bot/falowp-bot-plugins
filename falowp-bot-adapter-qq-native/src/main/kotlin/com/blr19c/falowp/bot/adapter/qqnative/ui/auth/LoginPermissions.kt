package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import tools.jackson.databind.JsonNode

/**
 * 新授所有者权限或启用密钥复核时，必须随本次请求提交管理密码，由设置入口校验
 */
internal fun JsonNode.role(previous: LoginCredential? = null): ConsoleRole {
    val role = ConsoleRole.valueOf(text("role"))
    val grantOwner = role == ConsoleRole.OWNER && previous?.role != ConsoleRole.OWNER
    val trustKey = path("ownerVerification").asBoolean(false) && previous?.ownerVerification != true
    if ((grantOwner || trustKey) && path("password").asString("").isEmpty()) throw SecurityException()
    return role
}

/**
 * 校验角色允许配置的会话和能力范围
 */
internal fun JsonNode.permissions(role: ConsoleRole): ConsolePermissions {
    fun read(name: String, pattern: Regex): Set<String>? {
        val array = get(name) ?: return null
        require(array.isArray && array.size() <= 512)
        return buildSet {
            for (value in array) {
                require(value.isString && pattern.matches(value.asString()))
                add(value.asString())
            }
        }
    }
    val chats = read("chats", Regex("[1-9][0-9]{0,18}/(friends|groups)/[1-9][0-9]{0,18}"))
    val capabilities = read("capabilities", Regex("[a-zA-Z0-9_.:-]{1,160}"))
    require(chats == null || role == ConsoleRole.CHAT && chats.isNotEmpty())
    require(capabilities == null || role == ConsoleRole.ADMIN)
    return ConsolePermissions(chats, capabilities)
}
