package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiAccessMessages
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import tools.jackson.databind.JsonNode

/**
 * 接入客户端配置,身份类型和权限只能由可信配置确定
 */
internal object AiAccessClients {
    /**
     * 启动时校验客户端配置和凭据,拒绝重复标识或共用Token
     */
    fun validate() {
        val clients = AiConfig.access().path("clients")
        require(clients.isArray) { "接入客户端必须配置为数组" }
        val ids = mutableSetOf<String>()
        val tokens = mutableSetOf<String>()
        clients.forEach { client ->
            val caller = caller(client)
            require(ids.add(caller.id)) { "客户端ID不能重复" }
            val token = client.path("token")
            require(token.isString && token.asString().length in 32..4096) { "客户端Token长度必须为32到4096字符" }
            require(tokens.add(token.asString())) { "不同客户端必须使用独立Token" }
        }
    }

    /**
     * 解析明确的机器人运行目标,不按平台名称猜测账号
     */
    fun target(value: JsonNode): BotTarget? {
        if (value.isMissingNode || value.isNull) return null
        require(value.isObject && value.propertyNames().all { it in setOf("adapterId", "botId", "sourceId") }) {
            "目标格式不正确"
        }
        return readTarget(value)
    }

    private fun readTarget(value: JsonNode): BotTarget {
        require(listOf("adapterId", "botId", "sourceId").all {
            value.path(it).isString && value.path(it).asString().isNotBlank()
        }) { "目标配置不完整" }
        return BotTarget(
            value.path("adapterId").asString(),
            value.path("botId").asString(),
            value.path("sourceId").asString()
        )
    }

    private fun targets(value: JsonNode): Set<BotTarget> {
        require(value.isArray) { "目标范围必须是数组" }
        return value.iterator().asSequence().map { requireNotNull(target(it)) { "目标不能为空" } }.toSet()
    }

    /**
     * 旧配置只按会话 ID 匹配，指定来源类型后可区分同号的群和用户
     */
    private fun observeTargets(value: JsonNode): Set<AiMessageTarget> {
        if (value.isMissingNode) return emptySet()
        require(value.isArray) { "订阅范围必须是数组" }
        return value.mapTo(mutableSetOf()) { item ->
            require(item.isObject && item.propertyNames().all { it in setOf("adapterId", "botId", "sourceId", "sourceType") }) {
                "订阅目标格式不正确"
            }
            (val adapterId, val botId, val sourceId) = readTarget(item)
            val type = item.get("sourceType")?.let { SourceTypeEnum.valueOf(it.asString("")) }
            AiMessageTarget(adapterId, botId, sourceId, type)
        }
    }

    /**
     * 从可信配置构建客户端权限上限,用户身份由消息凭据提供
     */
    fun caller(client: JsonNode): AiAccessCaller {
        require(client.isObject && client.propertyNames().all {
            it in setOf(
                "id", "token", "type", "auth", "capabilities", "allowedTargets", "defaultTarget",
                "observeSystem", "observeMessages", "observeTargets", "messageMode"
            )
        }) { "客户端包含不支持的配置项" }
        val id = client.path("id").asString("")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "客户端ID格式不正确" }
        val type = CapabilityIdentity.Type.valueOf(client.path("type").asString(""))
        val auth = ApiAuth.valueOf(client.path("auth").asString("ORDINARY_MEMBER"))
        val configured = client.path("capabilities")
        require(configured.isMissingNode || configured.isNull || configured.isArray && configured.all {
            it.isString && it.asString().isNotBlank()
        }) { "能力白名单必须是字符串数组,元素不能为空" }
        val capabilities =
            if (configured.isArray) configured.iterator().asSequence().map { it.asString() }.toSet() else null
        val allowed = client.path("allowedTargets").takeUnless { it.isMissingNode || it.isNull }?.let(::targets)
        val defaultTarget = target(client.path("defaultTarget"))
        val observed = observeTargets(client.path("observeTargets"))
        for (key in listOf("observeMessages", "observeSystem")) {
            require(!client.has(key) || client.path(key).isBoolean) { "观察开关必须是布尔值" }
        }
        val observeMessages = client.path("observeMessages").asBoolean(false)
        val observeSystem = client.path("observeSystem").asBoolean(false)
        require(allowed == null || defaultTarget == null || defaultTarget in allowed) { "默认目标必须在允许调用的范围内" }
        require(type == CapabilityIdentity.Type.USER || !observeMessages) { "服务客户端不能订阅用户消息,请配置独立的用户客户端" }
        require(type == CapabilityIdentity.Type.SERVICE || defaultTarget == null && !observeSystem) {
            "用户客户端不能配置默认目标或订阅系统事件"
        }
        require(!observeMessages || observed.isNotEmpty()) { "订阅用户消息必须指定observeTargets" }
        require(!observeSystem || auth == ApiAuth.ADMINISTRATOR) { "系统事件需要管理员权限" }
        val mode = client.path("messageMode").takeUnless { it.isMissingNode } ?: AiConfig.node("messageMode")
        return AiAccessCaller(
            id, type, auth, capabilities, allowed, defaultTarget,
            observeSystem, observeMessages, observed, AiConfig.mode(mode)
        )
    }

    /**
     * 返回当前客户端配置,不包含访问凭据
     */
    fun effective(caller: AiAccessCaller): Map<String, Any?> = mapOf(
        "id" to caller.id, "type" to caller.type, "auth" to caller.auth,
        "capabilities" to caller.capabilities, "allowedTargets" to caller.allowedTargets,
        "defaultTarget" to caller.defaultTarget, "observeSystem" to caller.observeSystem,
        "observeMessages" to caller.observeMessages, "observeTargets" to caller.observeTargets,
        "messageMode" to caller.messageMode, "invocationSeconds" to AiConfig.invocationSeconds(),
        "heartbeatSeconds" to 15, "replaySupported" to false, "order" to AiAccessMessages.order
    )
}
