package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeCardMessage
import com.blr19c.falowp.bot.adapter.qqnative.adapter.qqNative
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.annotation.categoryOf
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.capability.core.CapabilityInfo
import com.blr19c.falowp.bot.system.capability.core.CapabilityRegister
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.lang.reflect.InvocationTargetException
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.callSuspendBy
import kotlin.reflect.full.findAnnotations
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.kotlinFunction

/**
 * 将 system 能力注解桥接到 QQ 扩展接收者，保留消息转换与会话校验
 */
internal object NativeCapabilities {
    private val registrations by lazy {
        listOf("Base", "Private", "Group", "GroupFile", "Qzone").flatMap { category ->
            val name = "com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.QQNative${category}ApiExpandKt"
            Class.forName(name).declaredMethods.mapNotNull { method ->
                val metadata = method.getAnnotation(Capability::class.java) ?: return@mapNotNull null
                create(
                    requireNotNull(method.kotlinFunction),
                    metadata,
                    metadata.categoryOf(method.declaringClass),
                    requireNotNull(method.getAnnotation(NativeCapabilityPolicy::class.java))
                )
            }
        }.also { entries ->
            check(entries.map { it.info.id }.distinct().size == entries.size) { "QQ Native 能力标识重复" }
        }
    }
    private var registered = false

    @Synchronized
    fun register() {
        if (registered) return
        val completed = mutableListOf<CapabilityRegister>()
        try {
            registrations.forEach {
                it.register()
                completed.add(it)
            }
            registered = true
        } catch (error: Exception) {
            completed.forEach { it.unregister() }
            throw error
        }
    }

    private fun create(
        function: KFunction<*>,
        metadata: Capability,
        category: String,
        policy: NativeCapabilityPolicy
    ): CapabilityRegister {
        val descriptions = function.findAnnotations<CapabilityParam>().associate { it.name to it.desc }
        val id = metadata.id.removePrefix("qqnative.")
        val info = CapabilityInfo(
            metadata.id, "adapter-qq-native（本地 QQ / QQNT）：${metadata.name}",
            "adapter-qq-native（本地 QQ / QQNT）适配器能力，仅适用于此适配器登录的账号，不适用于官方 QQ 或其他适配器。${metadata.desc.ifBlank { metadata.name }}。${
                NativeCapabilityPermissions.description(
                    metadata
                )
            }",
            if (metadata.inputSchema.isBlank()) NativeCapabilitySchema.input(function, descriptions)
            else Json.readJsonNode(metadata.inputSchema),
            if (metadata.outputSchema.isBlank()) NativeCapabilitySchema.output(function.returnType)
            else Json.readJsonNode(metadata.outputSchema),
            metadata.auth, metadata.readOnly, category = category
        )
        return CapabilityRegister(info, { input ->
            val bot = resolveBotApi(QQNativeApplication::class)
            require(bot.receiveMessage.adapter.id == "QQNative") { "该能力仅支持 QQ Native 机器人" }
            val api = bot.qqNative()
            NativeCapabilityTargets.check(this, api, input, id)
            NativeCapabilityPermissions.check(auth, api, input, metadata, policy)
            checkDefaults(api, input, policy)
            if (NativeCapabilityMessages.send(id, input, api, bot)) Json.readJsonNode("null")
            else invoke(function, api, input)
        }, QQNativeApplication::class, ::available)
    }

    /**
     * 已选择机器人时仅展示本适配器能力，服务调用可先发现能力再指定目标
     */
    private fun available(context: CapabilityContext): Boolean {
        context.target?.let { return it.adapterId == QQNativeApplication::class.java.name }
        context.botApi?.let { return it.receiveMessage.adapter.id == "QQNative" }
        return context.identity.type == CapabilityIdentity.Type.SERVICE
    }

    private fun checkDefaults(api: QQNativeBotApi, input: JsonNode, metadata: NativeCapabilityPolicy) {
        metadata.defaults.forEach { entry ->
            val name = entry.substringBefore('=')
            if (input.has(name)) return@forEach
            (val source, val sender) = api.receiveMessage
            val available = when (entry.substringAfter('=')) {
                "source" -> source.type == SourceTypeEnum.GROUP && source.id.isNotBlank()
                "sender" -> sender.id.isNotBlank()
                else -> false
            }
            require(available) { "当前会话无法提供 $name，请显式传入" }
        }
    }

    private suspend fun invoke(function: KFunction<*>, api: QQNativeBotApi, input: JsonNode): JsonNode {
        val arguments = mutableMapOf<KParameter, Any?>()
        arguments[function.parameters.first { it.kind == KParameter.Kind.EXTENSION_RECEIVER }] = api
        function.valueParameters.forEach { parameter ->
            val value = input.path(requireNotNull(parameter.name))
            if (!value.isMissingNode) {
                arguments[parameter] = NativeCapabilitySchema.decode(value, parameter.type, api)
            } else if (!parameter.isOptional && !parameter.isVararg) {
                require(parameter.type.isMarkedNullable) { "缺少参数:${parameter.name}" }
                arguments[parameter] = null
            }
        }
        val result = try {
            function.callSuspendBy(arguments)
        } catch (error: InvocationTargetException) {
            throw error.targetException
        }
        return when (result) {
            null, Unit -> Json.readJsonNode("null")
            is QQNativeCardMessage -> result.json.deepCopy()
            else -> Json.readJsonNode(Json.toJsonString(result))
        }
    }
}
