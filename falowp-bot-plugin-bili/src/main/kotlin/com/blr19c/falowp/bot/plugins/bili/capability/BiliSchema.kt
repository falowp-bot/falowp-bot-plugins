package com.blr19c.falowp.bot.plugins.bili.capability

import com.blr19c.falowp.bot.plugins.bili.api.video.VideoId
import com.blr19c.falowp.bot.system.json.Json
import com.fasterxml.jackson.annotation.JsonProperty
import tools.jackson.databind.JsonNode
import java.time.Instant
import kotlin.reflect.*
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.jvm.javaField

/**
 * 使用接口模型的JSON字段名,保留默认参数、枚举和可空类型
 * 评论回复和转发动态可以递归,返回说明只展开一次同类型对象
 */
internal object BiliSchema {
    fun parameters(inputs: List<KParameter>) = json(fields(inputs, null, true, emptySet()))

    fun input(type: KType) = json(schema(type, true, emptySet()))

    fun output(type: KType) = json(schema(type, false, emptySet()))

    private fun json(value: Any): JsonNode = Json.readJsonNode(Json.toJsonString(value))

    private fun fields(
        parameters: List<KParameter>, owner: KType?, input: Boolean, parents: Set<KClass<*>>
    ): Map<String, Any> {
        val properties = linkedMapOf<String, Any>()
        val required = mutableListOf<String>()
        val model = owner?.classifier as? KClass<*>
        val members = model?.memberProperties?.associateBy { it.name }
        //分页对象中的List<T>沿用具体接口的元素类型
        val arguments = model?.typeParameters.orEmpty().zip(owner?.arguments.orEmpty()).toMap()
        for (parameter in parameters) {
            val name = requireNotNull(parameter.name)
            val field = members?.get(name)?.javaField?.getAnnotation(JsonProperty::class.java)?.value ?: name
            properties[field] = schema(parameter.type, input, parents, arguments)
            if (input && !parameter.isOptional) required.add(field)
        }
        return mapOf("type" to "object", "properties" to properties, "required" to required, "additionalProperties" to !input)
    }

    private fun schema(
        type: KType, input: Boolean, parents: Set<KClass<*>>,
        arguments: Map<KTypeParameter, KTypeProjection> = emptyMap()
    ): Map<String, Any> {
        val classifier = type.classifier
        if (classifier is KTypeParameter) return schema(requireNotNull(arguments[classifier]?.type), input, parents)
        val klass = classifier as? KClass<*> ?: return emptyMap()
        val description = when (klass) {
            VideoId::class -> "完整BV号或av开头的AV号"
            VideoId.Bv::class -> "完整BV号"
            Instant::class -> "ISO 8601时间,包含时区"
            else -> null
        }
        val result = when (klass) {
            String::class, VideoId::class, VideoId.Bv::class, Instant::class -> mapOf("type" to "string")
            Unit::class -> mapOf("type" to "null")
            Int::class, Long::class -> mapOf("type" to "integer")
            Float::class, Double::class -> mapOf("type" to "number")
            Boolean::class -> mapOf("type" to "boolean")
            List::class -> mapOf(
                "type" to "array", "items" to schema(requireNotNull(type.arguments.single().type), input, parents, arguments)
            )
            Map::class -> mapOf("type" to "object")
            else -> when {
                klass.java.isEnum -> mapOf("type" to "string", "enum" to klass.java.enumConstants.toList())
                klass in parents || klass.isAbstract || klass.isSealed -> {
                    check(!input) { "请为B站参数提供具体模型:$type" }
                    mapOf("type" to "object")
                }
                else -> {
                    val constructor = requireNotNull(klass.primaryConstructor) { "不支持的B站模型:$type" }
                    fields(constructor.parameters, type, input, parents + klass)
                }
            }
        }.toMutableMap()
        if (description != null) result["description"] = description
        if (type.isMarkedNullable) {
            result["type"] = listOf(result.getValue("type"), "null")
            if (klass.java.isEnum) result["enum"] = klass.java.enumConstants.toList() + listOf(null)
        }
        return result
    }
}
