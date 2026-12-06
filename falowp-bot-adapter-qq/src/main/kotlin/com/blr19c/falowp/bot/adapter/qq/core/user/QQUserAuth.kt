package com.blr19c.falowp.bot.adapter.qq.core.user

import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.systemConfigListProperty

/**
 * 按系统管理员配置和 QQ 群角色映射用户权限
 */
internal object QQUserAuth {
    fun resolve(id: String, role: String = ""): ApiAuth = when {
        id.isNotBlank() && id in systemConfigListProperty("administrator") { emptyList() } -> ApiAuth.ADMINISTRATOR
        role == "owner" || role == "admin" -> ApiAuth.MANAGER
        else -> ApiAuth.ORDINARY_MEMBER
    }
}
