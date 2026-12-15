package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.auth.GuestRequest
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliErrorKind
import com.blr19c.falowp.bot.plugins.bili.api.submission.SubmissionRequest
import com.blr19c.falowp.bot.plugins.bili.api.video.VideoId
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliPlugin
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliRuntime
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityException
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.capability.core.CapabilityInfo
import com.blr19c.falowp.bot.system.capability.core.CapabilityRegister
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.withContext
import tools.jackson.databind.JsonNode
import java.lang.reflect.InvocationTargetException
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.callSuspendBy
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.javaType

/**
 * 仅绑定显式选取的业务方法,与消息和定时任务共用插件的客户端和生命周期
 */
internal fun biliCapabilities(runtime: BiliRuntime): List<CapabilityRegister> {
    val registry = BiliCapabilities()
    registry.content(runtime.client)
    registry.community(runtime.client)
    registry.submission(runtime.client.submission)
    registry.subscriptions(runtime)
    runtime.config.uploadDirectory?.let { registry.uploads(runtime.client, it) }
    return registry.entries
}

/**
 * 公开查询、账号查询和账号操作分别声明,不从方法名推断权限
 */
internal class BiliCapabilities {
    val entries = mutableListOf<CapabilityRegister>()

    /**
     * 公开查询默认隔离登录态，只有明确允许的查询才可在超级管理员调用时使用账号
     */
    fun read(
        id: String, name: String, method: KFunction<*>, desc: String = "", allowAdminSession: Boolean = false
    ) = register(id, name, method, desc, ApiAuth.ORDINARY_MEMBER, true, allowAdminSession)

    fun account(id: String, name: String, method: KFunction<*>, desc: String = "") =
        register(id, name, method, desc, ApiAuth.ADMINISTRATOR, true)

    fun write(id: String, name: String, method: KFunction<*>, desc: String = "") =
        register(id, name, method, desc, ApiAuth.ADMINISTRATOR, false)

    fun manage(id: String, name: String, method: KFunction<*>) =
        register(id, name, method, "仅操作当前会话", ApiAuth.MANAGER, false)

    private fun register(
        id: String, name: String, method: KFunction<*>, desc: String, auth: ApiAuth, readOnly: Boolean,
        allowAdminSession: Boolean = false
    ) {
        val parameters = method.valueParameters
        val context = parameters.singleOrNull { it.type.classifier == CapabilityContext::class }
        val inputs = parameters.filterNot { it == context }
        //单个请求模型直接使用其字段,稿件统一放在options中以便复用草稿快照
        val options = inputs.singleOrNull()?.takeIf {
            it.name == "options" && it.type.classifier != SubmissionRequest::class
        }
        val info = CapabilityInfo(
            "bili.$id", "B站$name", desc,
            options?.let { BiliSchema.input(it.type) } ?: BiliSchema.parameters(inputs),
            BiliSchema.output(method.returnType), auth, readOnly, category = "哔哩哔哩",
            requiresTarget = context != null
        )
        entries.add(CapabilityRegister(info, { input ->
            val arguments = mutableMapOf<KParameter, Any?>()
            context?.let { arguments[it] = this }
            for (parameter in inputs) {
                val value = if (parameter == options) input else input.path(requireNotNull(parameter.name))
                if (!value.isMissingNode) arguments[parameter] = decode(parameter, value)
            }
            val guest = readOnly && info.auth == ApiAuth.ORDINARY_MEMBER &&
                    !(allowAdminSession && this.auth == ApiAuth.ADMINISTRATOR)
            val result = try {
                if (guest) withContext(GuestRequest()) { method.callSuspendBy(arguments) }
                else method.callSuspendBy(arguments)
            } catch (ex: InvocationTargetException) {
                throw ex.targetException.asCapabilityError()
            } catch (ex: BiliApiException) {
                throw ex.asCapabilityError()
            }
            if (result == null || result == Unit) Json.readJsonNode("null")
            else Json.readJsonNode(Json.toJsonString(result))
        }, BiliPlugin::class, { (val botApi, val message, val identity) ->
            context == null || botApi != null || message != null || identity.type == CapabilityIdentity.Type.SERVICE
        }))
    }

    private fun Throwable.asCapabilityError(): Throwable {
        if (this !is BiliApiException) return this
        val reason = when (kind) {
            BiliErrorKind.AUTHENTICATION -> Reason.AUTHENTICATION
            BiliErrorKind.FORBIDDEN -> Reason.FORBIDDEN
            BiliErrorKind.RISK_CONTROL -> Reason.RISK_CONTROL
            BiliErrorKind.RATE_LIMIT -> Reason.RATE_LIMIT
            BiliErrorKind.NOT_FOUND -> Reason.NOT_FOUND
            BiliErrorKind.INVALID_RESPONSE -> Reason.INVALID_RESPONSE
            BiliErrorKind.BUSINESS -> Reason.BUSINESS
            BiliErrorKind.NETWORK -> Reason.NETWORK
            BiliErrorKind.TIMEOUT -> Reason.SERVICE_TIMEOUT
            BiliErrorKind.SERVER -> Reason.UNAVAILABLE
        }
        return CapabilityException(reason, (code ?: status)?.toLong())
    }

    private fun decode(parameter: KParameter, value: JsonNode): Any? {
        if (value.isNull) return null
        return when (parameter.type.classifier) {
            VideoId::class -> {
                val id = value.asString()
                if (id.startsWith("av", ignoreCase = true)) VideoId.Av(id.drop(2)) else VideoId.Bv(id)
            }
            VideoId.Bv::class -> VideoId.Bv(value.asString())
            else -> {
                val mapper = Json.objectMapper()
                val type = mapper.typeFactory.constructType(parameter.type.javaType)
                try {
                    mapper.readValue<Any>(value.toString(), type)
                } catch (_: Exception) {
                    throw IllegalArgumentException("B站参数无效:${parameter.name}")
                }
            }
        }
    }
}
