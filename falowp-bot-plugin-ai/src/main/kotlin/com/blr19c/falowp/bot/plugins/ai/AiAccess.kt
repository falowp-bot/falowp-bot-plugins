package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.capability.*
import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import com.blr19c.falowp.bot.system.web.WebServer
import io.ktor.http.*
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import tools.jackson.databind.JsonNode
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 外部AI接入,访问权限只从服务端配置读取
 */
@Plugin(name = "AI接入", tag = "系统", hidden = true)
class AiAccess : PluginLifecycle {
    init {
        WebServer.registerRoute { install(route) }
    }

    internal fun install(root: Route) {
        root.route("/ai") {
            get("/capabilities") {
                guarded(call, "http") { caller -> call.json(AiCapabilities.tools(caller.context)) }
            }
            post("/capabilities/{id}/invoke") {
                guarded(call, "http") { caller ->
                    val body = call.jsonBody()
                    val id = requireNotNull(call.parameters["id"])
                    require(body.has("input")) { "缺少input" }
                    call.json(CapabilityManagement.invoke(id, caller.invocation(body), body.path("input"), options(body)))
                }
            }
            post("/executions") {
                guarded(call, "http") { caller ->
                    val body = call.jsonBody()
                    require(body.path("capabilityId").isString && body.has("input")) { "缺少capabilityId或input" }
                    pending.entries.removeIf { [id, context] ->
                        CapabilityManagement.execution(id, context)?.state != CapabilityExecutionState.RUNNING
                    }
                    val execution = CapabilityManagement.submit(
                        body.path("capabilityId").asString(), caller.invocation(body), body.path("input"), options(body)
                    )
                    pending[execution.id] = caller.context
                    call.json(execution, HttpStatusCode.Accepted)
                }
            }
            get("/executions") {
                guarded(call, "http") { caller ->
                    call.json(CapabilityManagement.executions(caller.context).filter { caller.visible(it) })
                }
            }
            get("/executions/{id}") {
                guarded(call, "http") { caller ->
                    val execution = caller.execution(requireNotNull(call.parameters["id"]))
                    if (execution == null) call.json(mapOf("error" to "执行记录不存在"), HttpStatusCode.NotFound)
                    else call.json(execution)
                }
            }
            post("/executions/{id}/cancel") {
                guarded(call, "http") { caller ->
                    val id = requireNotNull(call.parameters["id"])
                    if (caller.execution(id) == null) call.json(mapOf("error" to "执行记录不存在"), HttpStatusCode.NotFound)
                    else call.json(mapOf("cancelled" to CapabilityManagement.cancel(id, caller.context)))
                }
            }
            get("/events") {
                guarded(call, "http") { caller -> AiAccessEvents.stream(call, caller) }
            }
            post("/mcp") {
                guarded(call, "mcp") { caller -> AiMcp.handle(call, caller) }
            }
            get("/mcp") {
                guarded(call, "mcp") {
                    call.response.headers.append(HttpHeaders.Allow, "POST, DELETE")
                    call.respond(HttpStatusCode.MethodNotAllowed)
                }
            }
            delete("/mcp") {
                guarded(call, "mcp") { caller -> AiMcp.close(call, caller) }
            }
        }
    }

    override suspend fun onDisable() {
        AiMcp.clear()
        pending.forEach { [id, context] -> CapabilityManagement.cancel(id, context) }
        pending.clear()
    }

    private val pending = ConcurrentHashMap<String, CapabilityContext>()

    private suspend fun guarded(call: ApplicationCall, transport: String, block: suspend (AiAccessCaller) -> Unit) {
        if (!PluginRuntime.enabled(AiAccess::class) || !settings().path(transport).path("enabled").asBoolean(false)) {
            call.json(mapOf("error" to "接入未启用"), HttpStatusCode.ServiceUnavailable)
            return
        }
        try {
            val caller = authenticate(call)
            if (caller == null) {
                call.response.headers.append(HttpHeaders.WWWAuthenticate, "Bearer realm=\"falowp-ai\"")
                call.json(mapOf("error" to "访问凭据无效"), HttpStatusCode.Unauthorized)
                return
            }
            PluginRuntime.execute(AiAccess::class) { block(caller) }
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: SecurityException) {
            call.json(mapOf("error" to "没有访问权限"), HttpStatusCode.Forbidden)
        } catch (_: CapabilityTimeoutException) {
            call.json(mapOf("error" to "能力执行超时"), HttpStatusCode.GatewayTimeout)
        } catch (_: IllegalArgumentException) {
            call.json(mapOf("error" to "请求参数不正确"), HttpStatusCode.BadRequest)
        } catch (_: IllegalStateException) {
            call.json(mapOf("error" to "当前状态不允许执行"), HttpStatusCode.Conflict)
        } catch (_: Exception) {
            call.json(mapOf("error" to "执行失败"), HttpStatusCode.InternalServerError)
        }
    }

    private fun options(body: JsonNode): CapabilityOptions {
        val timeout = if (body.has("timeoutMillis")) body.path("timeoutMillis").asLong() else 60000L
        require(timeout in 1..600000) { "执行超时必须在1到600000毫秒之间" }
        return CapabilityOptions(timeout)
    }

    companion object {
        internal fun settings(): JsonNode = config("bot.plugin.ai.access").toJsonNode()

        internal fun authenticate(call: ApplicationCall): AiAccessCaller? {
            val settings = settings()
            call.request.headers[HttpHeaders.Origin]?.let { origin ->
                if (settings.path("allowedOrigins").none { it.asString() == origin }) throw SecurityException()
            }
            val authorization = call.request.headers[HttpHeaders.Authorization].orEmpty()
            if (!authorization.startsWith("Bearer ", ignoreCase = true)) return null
            val token = authorization.substringAfter(' ')
            if (token.length !in 32..4096) return null
            val clients = settings.path("clients")
            require(clients.isArray) { "请配置接入客户端" }
            require(clients.iterator().asSequence().map { it.path("id").asString() }.distinct().count() == clients.size()) { "客户端ID不能重复" }
            val client = clients.singleOrNull {
                val expected = it.path("token").asString("")
                expected.length >= 32 && MessageDigest.isEqual(hash(expected), hash(token))
            } ?: return null
            val id = client.path("id").asString("")
            require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "客户端ID格式不正确" }
            val auth = ApiAuth.valueOf(client.path("auth").asString("ORDINARY_MEMBER"))
            val fullAccess = client.path("fullAccess").asBoolean(false)
            val capabilities = if (fullAccess) null else client.path("capabilities").iterator().asSequence().map { it.asString() }.toSet()
            val targetNode = client.path("target")
            require(targetNode.isMissingNode || targetNode.isNull || targetNode.isObject) { "目标配置必须是对象" }
            val target = targetNode.takeIf { it.isObject }?.let {
                require(listOf("adapterId", "botId", "sourceId").all { key ->
                    it.path(key).isString && it.path(key).asString().isNotBlank()
                }) { "目标配置不完整" }
                BotTarget(it.path("adapterId").asString(), it.path("botId").asString(), it.path("sourceId").asString())
            }
            return AiAccessCaller(
                CapabilityContext("ai:external:$id", auth, capabilities, target = target),
                fullAccess = fullAccess && auth == ApiAuth.ADMINISTRATOR,
                observeSystem = fullAccess && auth == ApiAuth.ADMINISTRATOR && client.path("observeSystem").asBoolean(false),
                observeMessages = fullAccess && auth == ApiAuth.ADMINISTRATOR && client.path("observeMessages").asBoolean(false)
            )
        }

        private fun hash(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    }
}

internal data class AiAccessCaller(
    val context: CapabilityContext,
    val observeSystem: Boolean = false,
    val observeMessages: Boolean = false,
    val fullAccess: Boolean = false,
) {
    fun visible(execution: CapabilityExecution): Boolean = execution.callerId == context.callerId &&
        context.capabilities?.contains(execution.capabilityId) != false

    fun execution(id: String): CapabilityExecution? = CapabilityManagement.execution(id, context)?.takeIf { visible(it) }
}

internal suspend fun ApplicationCall.json(value: Any, status: HttpStatusCode = HttpStatusCode.OK) {
    if (!response.isCommitted) respondText(Json.toJsonString(value), ContentType.Application.Json, status)
}

/**
 * 限制接入请求体,包括未声明Content-Length的请求
 */
internal suspend fun ApplicationCall.jsonBody(): JsonNode {
    require(request.contentType().match(ContentType.Application.Json)) { "请求必须使用JSON" }
    val text = receiveChannel().readBoundedText(1048576)
    return try {
        Json.readJsonNode(text)
    } catch (ex: Exception) {
        throw IllegalArgumentException("JSON格式不正确", ex)
    }
}

internal suspend fun ByteReadChannel.readBoundedText(limit: Int): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = readAvailable(buffer, 0, buffer.size)
        if (count < 0) break
        require(bytes.size() + count <= limit) { "数据过大" }
        bytes.write(buffer, 0, count)
    }
    return bytes.toString(Charsets.UTF_8)
}
