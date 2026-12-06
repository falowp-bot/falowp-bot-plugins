package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.capability.CapabilityManagement
import com.blr19c.falowp.bot.system.json.Json
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import tools.jackson.databind.JsonNode
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * 支持独立会话的MCP Streamable HTTP接入
 * 使用JSON响应,执行事件由HTTP事件入口提供
 */
@Suppress("UastIncorrectHttpHeaderInspection") // MCP协议自定义请求头
internal object AiMcp {
    private val pluginVersion = Properties().apply {
        requireNotNull(AiMcp::class.java.getResourceAsStream("/ai-version.properties")).use { load(it) }
    }.getProperty("version")
    private val versions = setOf("2025-03-26", "2025-06-18", "2025-11-25")

    private class Session(val owner: String, val version: String) {
        var touched = System.nanoTime()
        var initialized = false
        val running = ConcurrentHashMap<String, Job>()
    }

    private val sessions = mutableMapOf<String, Session>()

    private fun prune() {
        val expired = sessions.filterValues { System.nanoTime() - it.touched > 1_800_000_000_000L }
        expired.forEach { [id, session] ->
            sessions.remove(id)
            session.running.values.forEach { it.cancel() }
        }
    }

    fun clear() = synchronized(sessions) {
        sessions.values.forEach { session -> session.running.values.forEach { it.cancel() } }
        sessions.clear()
    }

    suspend fun close(call: ApplicationCall, caller: AiAccessCaller) {
        val session = session(call, caller) ?: return
        synchronized(sessions) {
            sessions.remove(call.request.headers["Mcp-Session-Id"], session)
            session.running.values.forEach { it.cancel() }
        }
        call.respond(HttpStatusCode.NoContent)
    }

    private suspend fun session(call: ApplicationCall, caller: AiAccessCaller): Session? {
        val id = call.request.headers["Mcp-Session-Id"]
        if (id == null) {
            call.respond(HttpStatusCode.BadRequest)
            return null
        }
        val found = synchronized(sessions) {
            prune()
            sessions[id]?.takeIf { it.owner == caller.context.callerId }?.also { it.touched = System.nanoTime() }
        }
        if (found == null) call.respond(HttpStatusCode.NotFound)
        return found
    }

    suspend fun handle(call: ApplicationCall, caller: AiAccessCaller) {
        val version = call.request.headers["MCP-Protocol-Version"]
        require(version == null || version in versions) { "不支持的MCP协议版本" }
        val accept = call.request.headers[HttpHeaders.Accept].orEmpty()
        require(accept.contains("application/json") && accept.contains("text/event-stream")) { "不支持的响应类型" }
        val body = try {
            call.jsonBody()
        } catch (_: IllegalArgumentException) {
            call.json(error(null, -32700, "JSON格式不正确"))
            return
        }
        val id = body.path("id").takeUnless { it.isMissingNode }
        if (!body.isObject || body.path("jsonrpc").asString("") != "2.0" ||
            !body.path("method").isString || id?.let { !it.isString && !it.isNumber } == true
        ) {
            call.json(error(null, -32600, "无效的JSON-RPC请求"))
            return
        }
        val method = body.path("method").asString()
        val params = body.path("params")
        if (method == "initialize" && id != null) {
            if (!params.path("protocolVersion").isString || !params.path("clientInfo").isObject ||
                !params.path("capabilities").isObject || call.request.headers["Mcp-Session-Id"] != null
            ) {
                call.json(error(id, -32602, "初始化参数不正确"))
                return
            }
            val negotiated = params.path("protocolVersion").asString().takeIf { it in versions } ?: "2025-11-25"
            val sessionId = synchronized(sessions) {
                prune()
                if (sessions.size >= 128) null else UUID.randomUUID().toString().also {
                    sessions[it] = Session(caller.context.callerId, negotiated)
                }
            }
            if (sessionId == null) {
                call.respond(HttpStatusCode.TooManyRequests)
                return
            }
            call.response.headers.append("Mcp-Session-Id", sessionId)
            call.json(
                mapOf(
                    "jsonrpc" to "2.0", "id" to id, "result" to mapOf(
                        "protocolVersion" to negotiated,
                        "capabilities" to mapOf("tools" to mapOf("listChanged" to false)),
                        "serverInfo" to mapOf("name" to "falowp-bot-plugin-ai", "version" to pluginVersion)
                    )
                )
            )
            return
        }
        val session = session(call, caller) ?: return
        require(version == null || version == session.version) { "协议版本与会话不一致" }
        if (id == null) {
            if (!method.startsWith("notifications/")) {
                call.respond(HttpStatusCode.BadRequest)
                return
            }
            if (method == "notifications/initialized") synchronized(sessions) { session.initialized = true }
            if (method == "notifications/cancelled") {
                val key = Json.toJsonString(params.path("requestId"))
                session.running[key]?.cancel(CancellationException("MCP客户端取消调用"))
            }
            call.respond(HttpStatusCode.Accepted)
            return
        }
        if (method != "ping" && !synchronized(sessions) { session.initialized }) {
            call.json(error(id, -32600, "会话尚未初始化完成"))
            return
        }
        val key = Json.toJsonString(id)
        val job = currentCoroutineContext().job
        if (synchronized(sessions) {
                if (!sessions.containsValue(session)) true else session.running.putIfAbsent(key, job) != null
            }) {
            call.json(error(id, -32600, "请求ID正在执行"))
            return
        }
        try {
            val result: Any = when (method) {
                "ping" -> emptyMap()
                "tools/list" -> {
                    val infos = AiCapabilities.tools(caller.context)
                    val offset = if (params.has("cursor")) params.path("cursor").asString().toInt() else 0
                    require(offset in 0..infos.size) { "分页位置无效" }
                    val result = mutableMapOf<String, Any>("tools" to infos.drop(offset).take(128).map { info ->
                        mapOf(
                            "name" to AiCapabilities.toolName(info.id), "title" to info.name,
                            "description" to "${info.desc}; 能力ID:${info.id}",
                            "inputSchema" to caller.schema(info),
                            "annotations" to mapOf("readOnlyHint" to info.readOnly)
                        )
                    })
                    if (offset + 128 < infos.size) result["nextCursor"] = (offset + 128).toString()
                    result
                }

                "tools/call" -> {
                    require(params.path("name").isString && params.path("arguments").isObject) { "工具调用参数不正确" }
                    val info = AiCapabilities.tools(caller.context)
                        .find { AiCapabilities.toolName(it.id) == params.path("name").asString() }
                    if (info == null) {
                        call.json(error(id, -32602, "工具不存在或没有调用权限"))
                        return
                    }
                    try {
                        val arguments = params.path("arguments")
                        require(
                            arguments.propertyNames()
                                .all { it in setOf("input", "target", "message") }) { "工具参数不正确" }
                        val output =
                            CapabilityManagement.invoke(info.id, caller.invocation(arguments), arguments.path("input"))
                        toolResult(Json.toJsonString(output), false)
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: Exception) {
                        toolResult("能力执行失败:${ex.javaClass.simpleName}; 可通过HTTP执行记录查询详情", true)
                    }
                }

                else -> {
                    call.json(error(id, -32601, "方法不存在"))
                    return
                }
            }
            call.json(mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
        } catch (_: IllegalArgumentException) {
            call.json(error(id, -32602, "请求参数不正确"))
        } finally {
            session.running.remove(key, job)
        }
    }

    private fun toolResult(text: String, failed: Boolean): Map<String, Any> = mapOf(
        "content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to failed
    )

    private fun error(id: JsonNode?, code: Int, message: String): Map<String, Any?> = mapOf(
        "jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to code, "message" to message)
    )
}
