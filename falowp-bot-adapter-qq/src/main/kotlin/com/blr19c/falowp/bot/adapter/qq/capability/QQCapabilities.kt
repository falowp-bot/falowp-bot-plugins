package com.blr19c.falowp.bot.adapter.qq.capability

import com.blr19c.falowp.bot.adapter.qq.QQApplication
import com.blr19c.falowp.bot.adapter.qq.api.QQBotApi
import com.blr19c.falowp.bot.adapter.qq.api.qq
import com.blr19c.falowp.bot.adapter.qq.expand.event.QQInteractionEvent
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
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
 * 将system能力注解桥接到现有QQ扩展方法,保留参数默认值及原始返回结果
 */
internal object QQCapabilities {
    private val registrations by lazy {
        listOf("Message", "Media", "Interaction").flatMap { category ->
            val name = "com.blr19c.falowp.bot.adapter.qq.expand.QQ${category}ApiExpandKt"
            Class.forName(name).declaredMethods.mapNotNull { method ->
                val metadata = method.getAnnotation(Capability::class.java) ?: return@mapNotNull null
                create(requireNotNull(method.kotlinFunction), metadata)
            }
        }.also { entries ->
            check(entries.map { it.info.id }.distinct().size == entries.size) { "QQ能力标识重复" }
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
            completed.asReversed().forEach { it.unregister() }
            throw error
        }
    }

    private fun create(function: KFunction<*>, metadata: Capability): CapabilityRegister {
        val descriptions = function.findAnnotations<CapabilityParam>().associate { it.name to it.desc }
        val info = CapabilityInfo(
            metadata.id, "adapter-qq（官方QQ）：${metadata.name}",
            "仅适用于官方QQ适配器,不适用于QQ Native或其他适配器。${metadata.desc}。普通成员仅限当前会话,显式目标仍受授权范围限制",
            if (metadata.inputSchema.isBlank()) QQCapabilitySchema.input(function, descriptions)
            else Json.readJsonNode(metadata.inputSchema),
            Json.readJsonNode(metadata.outputSchema.also { require(it.isNotBlank()) { "QQ原始响应必须声明输出Schema" } }),
            metadata.auth, metadata.readOnly, category = metadata.category.ifBlank { "官方 QQ" }
        )
        return CapabilityRegister(info, { input ->
            val bot = resolveBotApi(QQApplication::class)
            require(bot.receiveMessage.adapter.id == "QQ") { "该能力仅支持官方QQ机器人" }
            val api = bot.qq()
            QQCapabilityTargets.check(this, api, input, metadata.id)
            invoke(function, api, input)
        }, QQApplication::class, ::available)
    }

    private fun available(context: CapabilityContext): Boolean {
        context.target?.let { return it.adapterId == QQApplication::class.java.name }
        context.botApi?.let { return it.receiveMessage.adapter.id == "QQ" }
        return context.identity.type == CapabilityIdentity.Type.SERVICE
    }

    private suspend fun invoke(function: KFunction<*>, api: QQBotApi, input: JsonNode): JsonNode {
        val arguments = mutableMapOf<KParameter, Any?>()
        arguments[function.parameters.first { it.kind == KParameter.Kind.EXTENSION_RECEIVER }] = api
        function.valueParameters.forEach { parameter ->
            if (parameter.type.classifier == QQInteractionEvent::class) {
                arguments[parameter] = QQCapabilityTargets.interaction(api)
            } else if (input.has(requireNotNull(parameter.name))) {
                arguments[parameter] = QQCapabilitySchema.decode(input.path(parameter.name), parameter.type)
            } else {
                require(parameter.isOptional) { "缺少参数:${parameter.name}" }
            }
        }
        val result = try {
            function.callSuspendBy(arguments)
        } catch (error: InvocationTargetException) {
            throw error.targetException
        }
        return if (result == null || result == Unit) Json.readJsonNode("null")
        else Json.readJsonNode(Json.toJsonString(result))
    }
}
