package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeCardMessage
import com.fasterxml.jackson.annotation.JsonProperty
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.json.Json
import java.net.URI
import java.nio.file.Path
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KType
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.javaField
import kotlin.reflect.jvm.javaType
import tools.jackson.databind.JsonNode

/**
 * 将 Kotlin 参数类型转换为 system 支持的 JSON Schema
 */
internal object NativeCapabilitySchema {
    private val mapper get() = Json.objectMapper()

    fun input(function: KFunction<*>, descriptions: Map<String, String>): JsonNode {
        val properties = function.valueParameters.associate { parameter ->
            val name = requireNotNull(parameter.name)
            val description =
                if (parameter.type.classifier == Duration::class) NativeCapabilityDescriptions.parameter(name)
                else descriptions[name] ?: NativeCapabilityDescriptions.parameter(name)
            name to schema(parameter.type).toMutableMap().apply {
                put(
                    "description",
                    description + if (parameter.isOptional || parameter.type.isMarkedNullable) "；可省略，不传 null" else ""
                )
            }
        }
        val required = function.valueParameters.filter { !it.isOptional && !it.type.isMarkedNullable }
            .map { requireNotNull(it.name) }
        return node(objectSchema(properties, required))
    }

    fun output(type: KType): JsonNode = node(if (type.isMarkedNullable) emptyMap() else schema(type, output = true))

    suspend fun decode(value: JsonNode, type: KType, api: QQNativeBotApi): Any? {
        require(!value.isNull || type.isMarkedNullable) { "参数不能为 null" }
        if (value.isNull) return null
        return when (type.classifier) {
            URI::class -> URI.create(value.asString())
            Path::class -> Path.of(value.asString())
            Duration::class -> value.asLong().also { require(it >= 0) { "时长不能为负数" } }.seconds
            else -> if (isChains(type)) NativeCapabilityMessages.decode(value, api)
            else mapper.convertValue<Any>(value, mapper.typeFactory.constructType(type.javaType))
        }
    }

    private fun schema(type: KType, parents: Set<KClass<*>> = emptySet(), output: Boolean = false): Map<String, Any> {
        val klass = type.classifier as? KClass<*> ?: return emptyMap()
        if (isChains(type)) return NativeCapabilityMessages.schema()
        return when {
            klass == Duration::class -> mapOf("type" to "integer", "description" to "时长，单位秒，0 表示解除禁言")
            klass == QQNativeCardMessage::class -> mapOf(
                "type" to "object",
                "description" to "Ark 卡片原始 JSON，可直接用作 card 消息段的 json 字段"
            )

            klass == Unit::class -> mapOf("type" to "null")
            klass in setOf(String::class, Char::class, URI::class, Path::class) -> mapOf("type" to "string")
            klass == Boolean::class -> mapOf("type" to "boolean")
            klass in setOf(Byte::class, Short::class, Int::class, Long::class) -> mapOf("type" to "integer")
            klass in setOf(Float::class, Double::class) -> mapOf("type" to "number")
            klass.java.isEnum -> mapOf(
                "type" to "string",
                "enum" to klass.java.enumConstants.map { (it as Enum<*>).name })

            JsonNode::class.java.isAssignableFrom(klass.java) || klass == Any::class -> emptyMap()
            Map::class.java.isAssignableFrom(klass.java) -> mapOf("type" to "object")
            Collection::class.java.isAssignableFrom(klass.java) || klass.java.isArray -> mapOf(
                "type" to "array",
                "items" to (type.arguments.firstOrNull()?.type?.let { schema(it, parents, output) } ?: emptyMap())
            )

            klass in parents -> emptyMap()
            else -> modelSchema(klass, parents + klass, output)
        }
    }

    private fun modelSchema(klass: KClass<*>, parents: Set<KClass<*>>, output: Boolean): Map<String, Any> {
        val constructor = klass.primaryConstructor ?: return mapOf("type" to "object")
        val members = klass.memberProperties.associateBy { it.name }
        val required = mutableListOf<String>()
        val properties = constructor.parameters.associate { parameter ->
            val name = requireNotNull(parameter.name)
            val jsonName = members[name]?.javaField?.getAnnotation(JsonProperty::class.java)?.value
                ?.takeIf { it.isNotBlank() } ?: name
            if (!parameter.type.isMarkedNullable && (output || !parameter.isOptional)) required.add(jsonName)
            jsonName to schema(parameter.type, parents, output).toMutableMap().apply {
                put("description", NativeCapabilityDescriptions.parameter(name))
            }
        }
        val computed = members.filterKeys { name -> constructor.parameters.none { it.name == name } }
            .mapValues { [_, property] -> schema(property.returnType, parents, output) }
        return objectSchema(properties + computed, required, output)
    }

    private fun objectSchema(properties: Map<String, Any>, required: List<String>, additional: Boolean = false) =
        mapOf(
            "type" to "object",
            "properties" to properties,
            "required" to required,
            "additionalProperties" to additional
        )

    private fun isChains(type: KType): Boolean =
        (type.classifier as? KClass<*>)?.java?.isArray == true && type.arguments.firstOrNull()?.type?.classifier == SendMessageChain::class

    private fun node(value: Any): JsonNode = Json.readJsonNode(Json.toJsonString(value))

}
