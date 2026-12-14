package com.blr19c.falowp.bot.plugins.ai.message

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessCaller
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessClients
import com.blr19c.falowp.bot.plugins.ai.access.AiInvocations
import com.blr19c.falowp.bot.plugins.ai.resource.AiResourceMessage
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.plugin.message.MessageMatch
import com.blr19c.falowp.bot.system.plugin.message.MessagePluginRegister
import com.blr19c.falowp.bot.system.runtime.SystemEvent
import com.blr19c.falowp.bot.system.runtime.SystemEvents

/**
 * 外部harness按消息插件顺序接收消息,前面的插件终止传播时不再执行
 */
internal object AiAccessMessages {
    private val messages by lazy {
        val configured = AiAccess.settings().path("order")
        require(
            configured.isMissingNode || configured.isIntegralNumber && configured.asString().toIntOrNull() != null
        ) { "外部AI顺序必须是整数" }
        MessagePluginRegister(
            order = configured.asInt(Int.MAX_VALUE),
            match = MessageMatch(customBlock = { message ->
                val settings = AiAccess.settings()
                settings.path("http").path("enabled").asBoolean(false) &&
                        settings.path("clients").any { client ->
                            runCatching { AiAccessClients.caller(client).observes(message) }.getOrDefault(false)
                        }
            }),
            terminateEvent = true,
            block = {
                val clients = AiAccess.settings().path("clients").mapNotNull { client ->
                    runCatching { AiAccessClients.caller(client) }.getOrNull()?.takeIf { it.observes(receiveMessage) }
                }
                if (clients.isEmpty()) return@MessagePluginRegister
                val target = AdapterApplication.targetOf(receiveMessage)
                val resources = AiResources.prepare(receiveMessage)
                val recipients = clients.associate { client ->
                    (val id, val expiresAt) = AiInvocations.create(client, this, target, resources)
                    AiMessageMode.record(receiveMessage, client.messageMode, client.callerId)
                    client.callerId to AiMessageRecipient(id, expiresAt, client.messageMode)
                }
                SystemEvents.publish(AiAccessMessageEvent(receiveMessage, resources, recipients))
            },
            originalClass = AiAccess::class
        )
    }

    val order: Int get() = messages.order

    fun configure() = messages.register()
}

internal data class AiAccessMessageEvent(
    val message: ReceiveMessage,
    val resources: AiResourceMessage,
    val recipients: Map<String, AiMessageRecipient>
) : SystemEvent

internal data class AiMessageRecipient(val invocationId: String, val expiresAt: Long, val messageMode: String)

internal fun AiAccessCaller.observes(message: ReceiveMessage, checkMode: Boolean = true): Boolean {
    if (!observeMessages || checkMode && !AiMessageMode.accepts(message, messageMode, callerId)) return false
    val target = AdapterApplication.targetOf(message)
    return target in observeTargets && allowedTargets?.contains(target) != false
}
