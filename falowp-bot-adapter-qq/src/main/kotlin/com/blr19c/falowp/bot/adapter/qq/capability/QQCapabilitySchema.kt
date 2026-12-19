package com.blr19c.falowp.bot.adapter.qq.capability

import com.blr19c.falowp.bot.adapter.qq.expand.event.QQInteractionEvent
import com.blr19c.falowp.bot.adapter.qq.expand.model.QQReply
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KType
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.full.valueParameters
import kotlin.reflect.jvm.javaType

/**
 * 将现有扩展参数转换为system支持的Schema,兼容QQ回复模式和键盘对象
 */
internal object QQCapabilitySchema {
    fun input(function: KFunction<*>, descriptions: Map<String, String>): JsonNode {
        val parameters = function.valueParameters.filter { it.type.classifier != QQInteractionEvent::class }
        val properties = parameters.associate { parameter ->
            val name = requireNotNull(parameter.name)
            name to schema(parameter.type).toMutableMap().apply {
                put("description", requireNotNull(descriptions[name]) { "缺少参数说明:$name" } +
                        if (parameter.isOptional) "；可省略,沿用扩展方法默认值" else "")
            }
        }
        return node(objectSchema(properties, parameters.filterNot { it.isOptional }.map { it.name!! }))
    }

    fun decode(value: JsonNode, type: KType): Any? {
        require(!value.isNull || type.isMarkedNullable) { "参数不能为null" }
        if (value.isNull) return null
        if (type.classifier == QQReply::class) {
            val mode = value.path("type").asString()
            if (mode in setOf("message", "event")) {
                val id = value.path("id").asString("")
                require(id.isNotBlank()) { "指定消息或事件回复时必须提供id" }
                return if (mode == "message") QQReply.Message(id) else QQReply.Event(id)
            }
            require(!value.has("id")) { "该回复模式不接受id" }
            return when (mode) {
                "auto" -> QQReply.Auto
                "active" -> QQReply.Active
                "wakeup" -> QQReply.Wakeup
                else -> error("不支持的回复模式:$mode")
            }
        }
        val mapper = Json.objectMapper()
        return mapper.convertValue<Any>(value, mapper.typeFactory.constructType(type.javaType))
    }

    private fun schema(type: KType): Map<String, Any> {
        val klass = type.classifier as KClass<*>
        val result = when {
            klass == QQReply::class -> objectSchema(
                mapOf(
                    "type" to mapOf(
                        "type" to "string", "enum" to listOf("auto", "active", "wakeup", "message", "event"),
                        "description" to "自动回复、主动发送、互动召回、回复指定消息、回复指定事件"
                    ),
                    "id" to mapOf(
                        "type" to "string",
                        "description" to "message/event 模式必填，必须匹配当前可信上下文。其他模式不传"
                    )
                ), listOf("type")
            )

            klass == String::class -> mapOf("type" to "string")
            klass == Boolean::class -> mapOf("type" to "boolean")
            klass == Int::class -> mapOf("type" to "integer")
            klass.java.isEnum -> mapOf(
                "type" to "string",
                "enum" to klass.java.enumConstants.map { (it as Enum<*>).name })

            klass == JsonNode::class -> keyboardContent()
            else -> {
                val constructor = requireNotNull(klass.primaryConstructor) { "不支持的能力参数类型:$type" }
                objectSchema(constructor.parameters.associate { parameter ->
                    val name = requireNotNull(parameter.name)
                    name to schema(parameter.type).toMutableMap().apply {
                        put("description", modelDescription(name))
                    }
                }, constructor.parameters.filterNot { it.isOptional }.map { it.name!! })
            }
        }.toMutableMap()
        if (type.isMarkedNullable) {
            result["type"] = listOf(result.getValue("type"), "null")
        }
        return result
    }

    private fun keyboardContent(): Map<String, Any> {
        val button = mapOf("type" to "object", "description" to "QQ 按钮定义，原样传递平台校验")
        val row = mapOf(
            "type" to "object",
            "properties" to mapOf("buttons" to mapOf("type" to "array", "items" to button))
        )
        return mapOf(
            "type" to "object", "description" to "QQ 自定义键盘内容，使用官方 rows/buttons 结构",
            "properties" to mapOf("rows" to mapOf("type" to "array", "items" to row))
        )
    }

    private fun modelDescription(name: String): String = when (name) {
        "title" -> "卡片标题,1至50字符"
        "description" -> "卡片摘要,1至200字符"
        "url" -> "卡片跳转HTTPS地址,不超过1024字符"
        "pictureUrl" -> "卡片封面HTTPS地址,不超过1024字符"
        "id" -> "键盘模板ID,与content二选一"
        "content" -> "自定义键盘内容,与id二选一"
        else -> error("缺少对象字段说明:$name")
    }

    private fun objectSchema(properties: Map<String, Any>, required: List<String>) = mapOf(
        "type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false
    )

    private fun node(value: Any): JsonNode = Json.readJsonNode(Json.toJsonString(value))
}
