package com.blr19c.falowp.bot.plugins.ai.access.http

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessCaller
import com.blr19c.falowp.bot.plugins.ai.access.AiAccessClients
import com.blr19c.falowp.bot.plugins.ai.access.AiInvocations
import com.blr19c.falowp.bot.plugins.ai.message.AiAccessMessageEvent
import com.blr19c.falowp.bot.plugins.ai.message.AiMessageMode
import com.blr19c.falowp.bot.plugins.ai.message.observes
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.capability.core.CapabilityExecution
import com.blr19c.falowp.bot.system.capability.core.CapabilityManagement
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.runtime.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * SSE传输,只推送消息入口已经接纳且当前仍有权观察的消息
 */
internal object AiAccessEvents {
    private val connections = Semaphore(16)

    private sealed interface Notice {
        data class Execution(val value: CapabilityExecution) : Notice
        data class Runtime(val value: SystemEventRecord) : Notice
        data object Connected : Notice
        data object Heartbeat : Notice
    }

    suspend fun stream(call: ApplicationCall, caller: AiAccessCaller) {
        check(connections.tryAcquire()) { "事件连接数量已达上限" }
        try {
            call.response.headers.append(HttpHeaders.CacheControl, "no-cache")
            call.response.headers.append("X-Accel-Buffering", "no")
            call.respondBytesWriter(ContentType.Text.EventStream) {
                var subscription: Map<String, Any?>? = null
                channelFlow {
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        CapabilityManagement.events().collect { send(Notice.Execution(it)) }
                    }
                    launch(start = CoroutineStart.UNDISPATCHED) {
                        SystemEvents.events().collect { send(Notice.Runtime(it)) }
                    }
                    send(Notice.Connected)
                    while (true) {
                        delay(15.seconds)
                        send(Notice.Heartbeat)
                    }
                }.collect { notice ->
                    val current = AiAccessAuthentication.authenticate(call)
                    if (current == null || current.id != caller.id || current.type != caller.type ||
                        !AiAccess.settings().path("http").path("enabled").asBoolean(false) ||
                        !PluginRuntime.enabled(AiAccess::class)
                    ) throw CancellationException("接入权限已失效")
                    val effective = AiAccessClients.effective(current)
                    if (subscription != effective) {
                        if (subscription == null) writeStringUtf8(": connected; query executions after reconnect\n\n")
                        event("subscription", effective)
                        subscription = effective
                    }
                    when (notice) {
                        Notice.Connected -> Unit
                        Notice.Heartbeat -> writeStringUtf8(": heartbeat\n\n")
                        is Notice.Execution -> if (current.visible(notice.value)) event("execution", notice.value)
                        is Notice.Runtime -> {
                            val record = notice.value
                            val value = record.event
                            if (value is AiAccessMessageEvent) {
                                if (value.recipients[current.callerId]?.messageMode == current.messageMode &&
                                    current.observes(value.message, checkMode = false)
                                ) {
                                    (val invocationId, val expiresAt) = value.recipients.getValue(current.callerId)
                                    if (AiInvocations.find(
                                            current,
                                            "${current.callerId}:$invocationId"
                                        ) == null
                                    ) return@collect
                                    event(
                                        "message", message(record, value) + mapOf(
                                            "invocationId" to invocationId,
                                            "invocationExpiresAt" to expiresAt
                                        )
                                    )
                                }
                            } else if (current.observeSystem) {
                                system(record)?.let { event("system", it) }
                            }
                        }
                    }
                    flush()
                }
            }
        } finally {
            connections.release()
        }
    }

    private suspend fun ByteWriteChannel.event(type: String, data: Any) {
        writeStringUtf8("event: $type\ndata: ${Json.toJsonString(data)}\n\n")
        flush()
    }

    internal fun message(record: SystemEventRecord, event: AiAccessMessageEvent): Map<String, Any?> {
        val message = event.message
        val bot = AdapterApplication.botInfos().singleOrNull {
            it["botId"] == message.self.id &&
                    (it["messageAdapterId"] == message.adapter.id || it["adapterId"] == message.adapter.id)
        }
        return mapOf(
            "sequence" to record.sequence, "timestamp" to record.timestamp,
            "adapterId" to message.adapter.id, "botId" to message.self.id,
            "target" to bot?.let {
                mapOf("adapterId" to it["adapterId"], "botId" to message.self.id, "sourceId" to message.source.id)
            },
            "sourceId" to message.source.id, "sourceType" to message.source.type.name,
            "messageId" to message.id, "userId" to message.sender.id, "nickname" to message.sender.nickname,
            "text" to event.resources.text, "attachments" to event.resources.attachments,
            "atMe" to message.atMe(), "mentioned" to AiMessageMode.mentioned(message)
        )
    }

    private fun system(record: SystemEventRecord): Map<String, Any>? {
        val event = when (val value = record.event) {
            is PluginStateEvent -> mapOf("type" to "plugin", "info" to value.info)
            is AdapterStateEvent -> mapOf("type" to "adapter", "info" to value.info)
            is ConfigChangedEvent -> mapOf("type" to "config", "key" to value.key)
            is PluginPublishedEvent -> mapOf(
                "type" to "pluginEvent", "eventClass" to value.event.javaClass.name,
                "sourceId" to value.event.source.id, "actorId" to value.event.actor.id
            )

            else -> return null
        }
        return mapOf("sequence" to record.sequence, "timestamp" to record.timestamp, "event" to event)
    }
}
