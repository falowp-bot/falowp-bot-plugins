package com.blr19c.falowp.bot.plugins.ai.access.http

import com.blr19c.falowp.bot.plugins.ai.AiAccess
import com.blr19c.falowp.bot.plugins.ai.access.*
import com.blr19c.falowp.bot.plugins.ai.access.mcp.AiMcp
import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.plugins.ai.resource.AiResources
import com.blr19c.falowp.bot.plugins.ai.resource.ResourceRejected
import com.blr19c.falowp.bot.system.capability.core.CapabilityManagement
import com.blr19c.falowp.bot.system.capability.core.CapabilityOptions
import com.blr19c.falowp.bot.system.capability.core.CapabilityTimeoutException
import com.blr19c.falowp.bot.system.plugin.PluginRuntime
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.CancellationException
import tools.jackson.databind.JsonNode

/**
 * HTTP路由与执行管理
 */
internal class AiAccessRoutes {
    internal fun install(root: Route) {
        root.route("/ai") {
            get("/resources/{id}") {
                guarded(call, "resources") { caller ->
                    val id = requireNotNull(call.parameters["id"])
                    AiInvocations.checkResource(caller, id)
                    try {
                        val resource = AiResources.read(id)
                        if (resource == null) {
                            call.json(mapOf("error" to "附件不存在或已过期"), HttpStatusCode.NotFound)
                        } else {
                            call.response.headers.append(HttpHeaders.CacheControl, "no-store")
                            call.response.headers.append("X-Content-Type-Options", "nosniff")
                            call.response.headers.append(HttpHeaders.ContentDisposition, "attachment")
                            call.respondBytes(resource.bytes, ContentType.parse(resource.mimeType))
                        }
                    } catch (ex: CancellationException) {
                        throw ex
                    } catch (ex: ResourceRejected) {
                        call.json(mapOf("error" to ex.message.orEmpty()), HttpStatusCode.UnprocessableEntity)
                    } catch (_: Exception) {
                        call.json(mapOf("error" to "附件读取失败"), HttpStatusCode.BadGateway)
                    }
                }
            }
            get("/access") {
                guarded(call, "http") { caller -> call.json(AiAccessClients.effective(caller)) }
            }
            get("/capabilities") {
                guarded(call, "http") { caller -> call.json(AiCapabilities.tools(caller.context)) }
            }
            post("/capabilities/{id}/invoke") {
                guarded(call, "http") { caller ->
                    val body = call.jsonBody()
                    val id = requireNotNull(call.parameters["id"])
                    require(body.isObject && body.has("input") && body.propertyNames().all {
                        it in setOf("input", "target", "message", "timeoutMillis")
                    }) { "调用参数不正确" }
                    val context = caller.invocation(body)
                    call.json(
                        AiCapabilities.invoke(
                            id,
                            context,
                            body.path("input"),
                            options(body)
                        )
                    )
                }
            }
            post("/executions") {
                guarded(call, "http") { caller ->
                    val body = call.jsonBody()
                    require(
                        body.isObject && body.path("capabilityId").isString && body.has("input") && body.propertyNames()
                            .all {
                                it in setOf("capabilityId", "input", "target", "message", "timeoutMillis")
                            }) { "调用参数不正确" }
                    val context = caller.invocation(body)
                    val execution = AiExecutions.submit(
                        body.path("capabilityId").asString(), context, body.path("input"), options(body)
                    )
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
                    if (caller.execution(id) == null) call.json(
                        mapOf("error" to "执行记录不存在"),
                        HttpStatusCode.NotFound
                    )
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

    private suspend fun guarded(call: ApplicationCall, transport: String, block: suspend (AiAccessCaller) -> Unit) {
        val enabled = if (transport == "resources") {
            listOf("http", "mcp").any { AiAccess.settings().path(it).path("enabled").asBoolean(false) }
        } else AiAccess.settings().path(transport).path("enabled").asBoolean(false)
        if (!PluginRuntime.enabled(AiAccess::class) || !enabled) {
            call.json(mapOf("code" to "PLUGIN_DISABLED", "error" to "AI接入未启用"))
            return
        }
        try {
            val caller = AiAccessAuthentication.authenticate(call)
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
        val configured = body.path("timeoutMillis")
        require(configured.isMissingNode || configured.isIntegralNumber && configured.canConvertToLong()) {
            "执行超时必须是整数"
        }
        val timeout = if (configured.isMissingNode) 60000L else configured.asLong()
        require(timeout in 1..600000) { "执行超时必须在1到600000毫秒之间" }
        return CapabilityOptions(timeout)
    }

}
