package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import tools.jackson.databind.JsonNode

/**
 * 可委派的角色与访问范围
 */
internal fun JsonNode.role(): ConsoleRole =
    ConsoleRole.valueOf(text("role")).also { require(it != ConsoleRole.OWNER) }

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
