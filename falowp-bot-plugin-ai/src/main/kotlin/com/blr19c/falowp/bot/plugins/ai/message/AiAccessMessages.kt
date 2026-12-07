package com.blr19c.falowp.bot.plugins.ai.message

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessCaller
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessClients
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
                clients.forEach { (val messageMode, val context) ->
                    AiMessageMode.record(receiveMessage, messageMode, context.callerId)
                }
                val resources = AiResources.prepare(receiveMessage)
                SystemEvents.publish(
                    AiAccessMessageEvent(
                    receiveMessage,
                    resources,
                    clients.associate { (val context, val messageMode) -> context.callerId to messageMode }
                ))
            },
            originalClass = AiAccess::class
        )
    }

    val order: Int get() = messages.order

    fun configure() = messages.register()

    fun adapterId(message: ReceiveMessage): String = AdapterApplication.botInfos().singleOrNull {
        it["botId"] == message.self.id &&
                (it["messageAdapterId"] == message.adapter.id || it["adapterId"] == message.adapter.id)
    }?.get("adapterId") ?: message.adapter.id
}

internal data class AiAccessMessageEvent(
    val message: ReceiveMessage,
    val resources: AiResourceMessage,
    val recipients: Map<String, String>
) : SystemEvent

internal fun AiAccessCaller.observes(message: ReceiveMessage, checkMode: Boolean = true): Boolean {
    if (!observeMessages || checkMode && !AiMessageMode.accepts(message, messageMode, context.callerId)) return false
    if (observeTargets.isEmpty()) return true
    val adapterId = AiAccessMessages.adapterId(message)
    return observeTargets.any { (val targetAdapterId = adapterId, val botId, val sourceId) ->
        targetAdapterId == adapterId && botId == message.self.id && sourceId == message.source.id
    }
}
