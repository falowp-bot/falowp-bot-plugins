package com.blr19c.falowp.bot.adapter.qqnative.ui.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeSessionPhase
import com.blr19c.falowp.bot.adapter.qqnative.core.session.QQNativeStatus
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleRole
import com.blr19c.falowp.bot.adapter.qqnative.ui.auth.ConsoleSessions
import com.blr19c.falowp.bot.adapter.qqnative.ui.chat.consoleApi
import com.blr19c.falowp.bot.system.adapterConfig
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.capability.core.*
import io.ktor.server.application.ApplicationCall
import tools.jackson.databind.JsonNode

/**
 * 服务身份由管理端建立，能力范围、机器人和权限不能通过请求体覆盖
 * 默认使用管理员可用的全部能力，配置了列表后只允许其中的完整ID
 */
internal object ConsoleCapabilities {
    private val accountActions = setOf(
        "qqnative.setSelfLongNick", "qqnative.setOnlineStatus", "qqnative.setQQAvatar",
        "qqnative.getQzonePosts", "qqnative.publishQzonePost",
        "qqnative.setFriendAddRequest", "qqnative.setGroupAddRequest"
    )

    private fun allowedCapabilities(): Set<String>? {
        val ids = adapterConfig("qqNative.ui.capabilities").toJsonNode()
        if (ids.isMissingNode) return null
        if (!ids.isArray) return emptySet()
        return ids.mapNotNull { it.asString("").trim().takeIf(String::isNotEmpty) }.toSet()
    }

    private fun context(
        sessions: ConsoleSessions, call: ApplicationCall, target: BotTarget? = null
    ): CapabilityContext {
        val access = sessions.access(call) ?: throw SecurityException()
        val caller = CapabilityContext(
            callerId = "qq-native:console", auth = ApiAuth.ADMINISTRATOR, capabilities = allowedCapabilities(),
            target = target, allowedTargets = setOfNotNull(target)
        )
        if (access.role == ConsoleRole.OWNER) return caller
        if (access.role != ConsoleRole.ADMIN) throw SecurityException()
        val granted = sessions.permissions(call).capabilities
        val eligible = CapabilityManagement.infos(caller).filter {
            it.delegable(access.method) && (granted?.contains(it.id) ?: !it.requiresPassword())
        }
        return caller.copy(capabilities = eligible.map { it.id }.toSet())
    }

    /**
     * 配置、凭据和系统写操作不能委派。其他写操作必须显式授权并使用本人的通行密钥复核
     */
    private fun CapabilityInfo.delegable(method: String) =
        id != "qqnative.getCookies" && !id.startsWith("system.config.") &&
                (readOnly || method == "passkey" && !id.startsWith("system.") &&
                        !inputSchema.path("properties").has("file") && !inputSchema.path("properties").has("chains"))

    fun checkConfigAccess(sessions: ConsoleSessions, call: ApplicationCall) {
        if (sessions.access(call)?.role != ConsoleRole.OWNER) throw SecurityException()
        val ids = CapabilityManagement.infos(context(sessions, call)).map { it.id }
        if ("system.config.get" !in ids || "system.config.update" !in ids) throw SecurityException()
    }

    fun list(sessions: ConsoleSessions, call: ApplicationCall): Map<String, Any> {
        val caller = context(sessions, call)
        val owner = sessions.access(call)?.role == ConsoleRole.OWNER
        val available = CapabilityManagement.infos(caller)
        val tools = if (owner && caller.capabilities != null) CapabilityManagement.infos(caller.copy(capabilities = null)) else available
        return mapOf(
            "tools" to tools, "allowed" to available.map { it.id },
            "requiresPassword" to tools.filter { it.requiresPassword() }.map { it.id },
            "verification" to if (owner) "password" else "passkey",
            "delegable" to if (owner) available.filter { it.delegable("passkey") }.map { it.id } else emptyList()
        )
    }

    fun resolve(body: JsonNode, status: QQNativeStatus, sessions: ConsoleSessions, call: ApplicationCall): Action {
        val id = body.path("id").asString("")
        val target = body.path("sourceId").asString("").takeIf { it.isNotBlank() }?.let {
            require(it.length <= 128 && status.phase == QQNativeSessionPhase.ONLINE)
            require(status.accountId != null && status.accountId == body.path("accountId").asString(""))
            BotTarget(QQNativeApplication::class.java.name, status.accountId, it)
        }
        val caller = context(sessions, call, target)
        if (caller.capabilities?.contains(id) == false) throw SecurityException()
        val info = CapabilityManagement.infos(caller).singleOrNull { it.id == id } ?: throw SecurityException()
        if (target == null && id in accountActions) {
            require(status.phase == QQNativeSessionPhase.ONLINE && status.accountId == body.path("accountId").asString(""))
            //账号级操作没有收件人，限定本次只能调用此能力，避免虚构会话目标
            return Action(caller.copy(botApi = status.consoleApi(), allowedTargets = null, capabilities = setOf(id)), info)
        }
        return Action(caller, info)
    }

    private fun CapabilityInfo.requiresPassword() = !readOnly || id == "system.config.get" || id == "qqnative.getCookies"

    class Action(private val caller: CapabilityContext, private val info: CapabilityInfo) {
        val requiresPassword = info.requiresPassword()

        suspend fun run(input: JsonNode): JsonNode {
            require(input.isObject)
            return CapabilityManagement.invoke(info.id, caller, input, CapabilityOptions(30000))
        }
    }
}
