package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeApplication
import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.qqNative
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeCardMessage
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.CapabilityContext
import com.blr19c.falowp.bot.system.capability.CapabilityInfo
import com.blr19c.falowp.bot.system.capability.CapabilityRegister
import com.blr19c.falowp.bot.system.json.Json
import java.lang.reflect.InvocationTargetException
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.callSuspendBy
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.kotlinFunction
import tools.jackson.databind.JsonNode

/**
 * 向 system 提供 QQ Native 扩展，供 AI 和外部能力调用共用
 */
internal object NativeCapabilities {
    private val registrations by lazy {
        listOf("Base", "Private", "Group", "GroupFile", "Qzone").flatMap { category ->
            val name = "com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.QQNative${category}ApiExpandKt"
            Class.forName(name).declaredMethods.mapNotNull { method ->
                val metadata = method.getAnnotation(NativeCapability::class.java) ?: return@mapNotNull null
                create(requireNotNull(method.kotlinFunction), metadata)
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

    private fun create(function: KFunction<*>, metadata: NativeCapability): CapabilityRegister {
        val descriptions = metadata.parameters.associate { it.substringBefore('=') to it.substringAfter('=') }
        val info = CapabilityInfo(
            "qqnative.${metadata.id}", "adapter-qq-native（本地 QQ / QQNT）：${metadata.description}",
            "adapter-qq-native（本地 QQ / QQNT）适配器能力，仅适用于此适配器登录的账号，不适用于官方 QQ 或其他适配器。${metadata.description}。${
                NativeCapabilityPermissions.description(
                    metadata
                )
            }",
            NativeCapabilitySchema.input(function, descriptions),
            NativeCapabilitySchema.output(function.returnType),
            metadata.auth, metadata.readOnly
        )
        return CapabilityRegister(info, { input ->
            val api = resolveNativeApi()
            NativeCapabilityPermissions.check(auth, api, input, metadata)
            checkDefaults(api, input, metadata)
            invoke(function, api, input)
        }, QQNativeApplication::class)
    }

    private suspend fun CapabilityContext.resolveNativeApi(): QQNativeBotApi {
        val api = resolveBotApi(QQNativeApplication::class)
        require(api.receiveMessage.adapter.id == "QQNative") { "该能力仅支持 QQ Native 机器人" }
        return api.qqNative()
    }

    private fun checkDefaults(api: QQNativeBotApi, input: JsonNode, metadata: NativeCapability) {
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
