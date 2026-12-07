package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.message.AiAccessMessages
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.capability.CapabilityContext
import com.blr19c.falowp.bot.system.capability.CapabilityInfo
import com.blr19c.falowp.bot.system.capability.CapabilityRegister
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.updateConfig
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode

/**
 * 按客户端ID管理接入配置,调用范围和消息订阅分别生效
 */
internal object AiAccessClients {
    private const val TARGET_SCHEMA =
        """{"type":"object","properties":{"adapterId":{"type":"string"},"botId":{"type":"string"},"sourceId":{"type":"string"}},"required":["adapterId","botId","sourceId"],"additionalProperties":false}"""
    private val nullableTargetSchema = TARGET_SCHEMA.replace("\"type\":\"object\",", "")
    private val fields =
        setOf("defaultTarget", "allowedTargets", "observeTargets", "observeMessages", "observeSystem", "messageMode")
    private val registered by lazy {
        val output = Json.readJsonNode("""{"type":"object"}""")
        val readSchema =
            Json.readJsonNode("""{"type":"object","properties":{"id":{"type":"string"}},"additionalProperties":false}""")
        val patchSchema =
            Json.readJsonNode("""{"type":"object","properties":{"id":{"type":"string"},"changes":{"type":"object","properties":{"defaultTarget":$nullableTargetSchema,"allowedTargets":{"type":"array","items":$TARGET_SCHEMA},"observeTargets":{"type":"array","items":$TARGET_SCHEMA},"observeMessages":{"type":"boolean"},"observeSystem":{"type":"boolean"},"messageMode":{"enum":["all","mention","mention_followup",null]}},"additionalProperties":false}},"required":["changes"],"additionalProperties":false}""")
        CapabilityRegister(
            CapabilityInfo(
                "ai.access.client.get",
                "接入客户端生效配置",
                "省略id时查询当前客户端,不返回Token",
                readSchema,
                output,
                ApiAuth.ADMINISTRATOR,
                true
            ), { input ->
                Json.readJsonNode(Json.toJsonString(read(this, input.path("id").asString(""))))
            }, AiAccess::class
        ).register()
        CapabilityRegister(
            CapabilityInfo(
                "ai.access.client.update",
                "修改接入客户端配置",
                "按ID修改默认目标、调用范围和订阅;当前连接热更新,重启后恢复YAML,不修改Token和权限",
                patchSchema,
                output,
                ApiAuth.ADMINISTRATOR,
                false
            ), { input ->
                Json.readJsonNode(Json.toJsonString(update(this, input.path("id").asString(""), input.path("changes"))))
            }, AiAccess::class
        ).register()
    }

    fun configure() = registered

    fun target(value: JsonNode): BotTarget? {
        if (value.isMissingNode || value.isNull) return null
        require(
            value.isObject && value.propertyNames()
                .all { it in setOf("adapterId", "botId", "sourceId") }) { "目标格式不正确" }
        require(listOf("adapterId", "botId", "sourceId").all {
            value.path(it).isString && value.path(it).asString().isNotBlank()
        }) { "目标配置不完整" }
        return BotTarget(
            value.path("adapterId").asString(),
            value.path("botId").asString(),
            value.path("sourceId").asString()
        )
    }

    private fun targets(value: JsonNode): List<BotTarget> {
        require(value.isArray) { "目标范围必须是数组" }
        return value.iterator().asSequence().map { requireNotNull(target(it)) { "目标不能为空" } }.distinct().toList()
    }

    fun caller(client: JsonNode): AiAccessCaller {
        val id = client.path("id").asString("")
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "客户端ID格式不正确" }
        val auth = ApiAuth.valueOf(client.path("auth").asString("ORDINARY_MEMBER"))
        val unrestricted = client.path("fullAccess").asBoolean(false)
        val fullAccess = unrestricted && auth == ApiAuth.ADMINISTRATOR
        val capabilities =
            if (unrestricted) null else client.path("capabilities").iterator().asSequence().map { it.asString() }
                .toSet()
        val legacy = target(client.path("target"))
        val defaultTarget = if (client.has("defaultTarget")) target(client.path("defaultTarget")) else legacy
        val allowed =
            if (client.has("allowedTargets")) targets(client.path("allowedTargets")) else listOfNotNull(legacy)
        val observed =
            if (client.has("observeTargets")) targets(client.path("observeTargets")) else listOfNotNull(legacy)
        require(fullAccess || defaultTarget == null || defaultTarget in allowed) { "默认目标必须在允许调用的范围内" }
        val mode = client.path("messageMode").takeUnless { it.isMissingNode || it.isNull }
            ?: AiConfig.node("messageMode")
        val messageMode = AiConfig.mode(mode)
        return AiAccessCaller(
            CapabilityContext("ai:external:$id", auth, capabilities, target = defaultTarget),
            observeSystem = fullAccess && client.path("observeSystem").asBoolean(false),
            observeMessages = fullAccess && client.path("observeMessages").asBoolean(false),
            fullAccess = fullAccess, allowedTargets = allowed, observeTargets = observed,
            messageMode = messageMode, legacyTarget = legacy != null
        )
    }

    /**
     * 返回生效范围,不包含访问凭据
     */
    fun effective(caller: AiAccessCaller): Map<String, Any?> = mapOf(
        "id" to caller.context.callerId.removePrefix("ai:external:"),
        "auth" to caller.context.auth,
        "fullAccess" to caller.fullAccess,
        "capabilities" to caller.context.capabilities,
        "defaultTarget" to caller.context.target,
        "allowedTargets" to if (caller.fullAccess) null else caller.allowedTargets,
        "observeSystem" to caller.observeSystem,
        "observeMessages" to caller.observeMessages,
        "observeTargets" to caller.observeTargets,
        "messageMode" to caller.messageMode,
        "legacyTarget" to caller.legacyTarget,
        "connectionMaxAgeSeconds" to null,
        "followUpSeconds" to AiConfig.followUpSeconds(),
        "heartbeatSeconds" to 15,
        "replaySupported" to false,
        "order" to AiAccessMessages.order
    )

    private fun clientId(context: CapabilityContext, id: String): String {
        if (!context.callerId.startsWith("ai:external:")) throw SecurityException("仅外部管理员可管理接入客户端")
        val currentId = context.callerId.removePrefix("ai:external:")
        val current = AiAccess.settings().path("clients").singleOrNull { it.path("id").asString() == currentId }
            ?: throw SecurityException("客户端已失效")
        if (context.auth != ApiAuth.ADMINISTRATOR || !caller(current).fullAccess) throw SecurityException("需要完全访问的管理员权限")
        return id.ifBlank { currentId }
    }

    fun read(context: CapabilityContext, id: String): Map<String, Any?> {
        val selectedId = clientId(context, id)
        val selected = AiAccess.settings().path("clients").singleOrNull { it.path("id").asString() == selectedId }
            ?: throw IllegalArgumentException("客户端不存在")
        return effective(caller(selected))
    }

    @Synchronized
    fun update(context: CapabilityContext, id: String, changes: JsonNode): Map<String, Any?> {
        val selectedId = clientId(context, id)
        require(changes.isObject && changes.propertyNames().all { it in fields }) { "仅允许修改目标和订阅配置" }
        require(
            listOf(
                "observeMessages",
                "observeSystem"
            ).all { !changes.has(it) || changes.path(it).isBoolean }) { "观察开关必须是布尔值" }
        val clients = Json.readJsonNode(Json.toJsonString(AiAccess.settings().path("clients")))
        require(clients.isArray) { "请配置接入客户端" }
        val selected = clients.singleOrNull { it.path("id").asString() == selectedId } as? ObjectNode
            ?: throw IllegalArgumentException("客户端不存在")
        changes.properties().forEach { selected.set(it.key, it.value) }
        val result = caller(selected)
        updateConfig("bot.plugin.ai.access.clients", clients)
        return effective(result) + mapOf("applied" to true, "requiresRestart" to false, "persistent" to false)
    }
}
