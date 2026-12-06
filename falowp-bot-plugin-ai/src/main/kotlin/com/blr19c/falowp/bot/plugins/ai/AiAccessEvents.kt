package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.capability.CapabilityManagement
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.runtime.*
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.utils.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Semaphore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

/**
 * 执行与运行状态通知,断线或消费缓慢时应重新查询当前状态
 */
internal object AiAccessEvents {
    private val connections = Semaphore(16)

    suspend fun stream(call: ApplicationCall, caller: AiAccessCaller) {
        check(connections.tryAcquire()) { "事件连接数量已达上限" }
        try {
            call.response.headers.append(HttpHeaders.CacheControl, "no-cache")
            call.response.headers.append("X-Accel-Buffering", "no")
            call.respondBytesWriter(ContentType.Text.EventStream) {
                val executions = CapabilityManagement.events().map { "execution" to it }
                val system = SystemEvents.events().mapNotNull { (val sequence, val timestamp, val value = event) ->
                    if (value is AiAccessMessageEvent) {
                        val message = value.message
                        val bot = AdapterApplication.botInfos().singleOrNull {
                            it["botId"] == message.self.id &&
                                    (it["messageAdapterId"] == message.adapter.id || it["adapterId"] == message.adapter.id)
                        }
                        return@mapNotNull "message" to mapOf(
                            "sequence" to sequence, "timestamp" to timestamp,
                            "adapterId" to message.adapter.id, "botId" to message.self.id,
                            "target" to bot?.let {
                                mapOf(
                                    "adapterId" to it["adapterId"],
                                    "botId" to message.self.id,
                                    "sourceId" to message.source.id
                                )
                            },
                            "sourceId" to message.source.id, "sourceType" to message.source.type.name,
                            "messageId" to message.id, "userId" to message.sender.id,
                            "nickname" to message.sender.nickname, "text" to message.content.message,
                            "atMe" to message.atMe()
                        )
                    }
                    val event = when (value) {
                        is PluginStateEvent -> mapOf("type" to "plugin", "info" to value.info)
                        is AdapterStateEvent -> mapOf("type" to "adapter", "info" to value.info)
                        is ConfigChangedEvent -> mapOf("type" to "config", "key" to value.key)
                        is PluginPublishedEvent -> mapOf(
                            "type" to "pluginEvent", "eventClass" to value.event.javaClass.name,
                            "sourceId" to value.event.source.id, "actorId" to value.event.actor.id
                        )

                        else -> return@mapNotNull null
                    }
                    "system" to mapOf("sequence" to sequence, "timestamp" to timestamp, "event" to event)
                }
                val heartbeat = flow {
                    while (true) {
                        delay(15000.milliseconds)
                        emit("heartbeat" to Unit)
                    }
                }
                var subscription: Map<String, Any?>? = null
                channelFlow {
                    launch(start = CoroutineStart.UNDISPATCHED) { executions.collect { send(it) } }
                    launch(start = CoroutineStart.UNDISPATCHED) { system.collect { send(it) } }
                    send("connected" to Unit)
                    heartbeat.collect { send(it) }
                }.collect { [type, data] ->
                    val current = AiAccess.authenticate(call)
                    if (current == null || current.context.callerId != caller.context.callerId ||
                        !AiAccess.settings().path("http").path("enabled").asBoolean(false) ||
                        !PluginRuntime.enabled(AiAccess::class)
                    ) {
                        throw CancellationException("接入权限已失效")
                    }
                    val effective = AiAccessClients.effective(current)
                    if (subscription != effective) {
                        if (subscription == null) writeStringUtf8(": connected; query executions after reconnect\n\n")
                        writeStringUtf8("event: subscription\ndata: ${Json.toJsonString(effective)}\n\n")
                        flush()
                        subscription = effective
                    }
                    when (type) {
                        "connected" -> Unit
                        "heartbeat" -> writeStringUtf8(": heartbeat\n\n")
                        "execution" -> {
                            val execution = data as com.blr19c.falowp.bot.system.capability.CapabilityExecution
                            if (!current.visible(execution)) return@collect
                            writeStringUtf8("event: execution\ndata: ${Json.toJsonString(execution)}\n\n")
                        }

                        "message" -> {
                            if (!current.observeMessages) return@collect
                            val message = data as Map<*, *>
                            if (current.messageMode == "mention" && message["atMe"] != true) return@collect
                            if (current.observeTargets.isNotEmpty()) {
                                val resolved = message["target"] as? Map<*, *>
                                if (current.observeTargets.none { (val adapterId, val botId, val sourceId) ->
                                        (resolved?.get("adapterId") ?: message["adapterId"]) == adapterId &&
                                                message["botId"] == botId && message["sourceId"] == sourceId
                                    }) return@collect
                            }
                            writeStringUtf8("event: message\ndata: ${Json.toJsonString(message)}\n\n")
                        }

                        "system" -> {
                            if (!current.observeSystem) return@collect
                            writeStringUtf8("event: system\ndata: ${Json.toJsonString(data)}\n\n")
                        }
                    }
                    flush()
                }
            }
        } finally {
            connections.release()
        }
    }
}
