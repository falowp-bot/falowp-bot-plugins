package com.blr19c.falowp.bot.adapter.qqnative.ui.capability

import com.blr19c.falowp.bot.adapter.qqnative.ui.http.text
import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tools.jackson.databind.JsonNode

/**
 * 按实际配置路径列出当前生效值，敏感项只返回路径
 * 保留JSON原文，避免浏览器把长整型ID转为浮点数后悄悄改写
 */
internal class ConsoleConfig {
    private val writes = Mutex()
    private val sensitive = Regex(
        "password|passwd|secret|credential|token|cookie|auth|(^|[.])key$|accesskey|apikey|privatekey|clientkey|sessionid|webhook|signature|bearer|passphrase|签名|密钥|密码|凭据",
        RegexOption.IGNORE_CASE
    )
    private val original = snapshot()

    private fun hidden(key: String, value: JsonNode): Boolean {
        if (sensitive.containsMatchIn(key.replace("-", "").replace("_", ""))) return true
        if (value.isObject) return value.propertyNames().any { hidden(it, value.path(it)) }
        if (value.isArray) return value.any { hidden(key, it) }
        if (!value.isString) return false
        val text = value.asString()
        return "PRIVATE KEY" in text || text.startsWith("Bearer ", true) ||
                "://" in text && ('@' in text || '?' in text) || text.startsWith("jdbc:")
    }

    private fun snapshot(): Map<String, String?> = buildMap {
        fun visit(key: String, node: JsonNode) {
            if (node.isObject && !node.isEmpty) {
                for (name in node.propertyNames()) {
                    if (name.isNotBlank() && '.' !in name) visit("$key.$name", node.path(name))
                }
            } else if (!node.isMissingNode) {
                put(key, if (hidden(key, node)) null else Json.toJsonString(node))
            }
        }
        visit("bot", config("bot").toJsonNode())
    }

    fun entries() = snapshot().toSortedMap().map { (val key, val value) ->
        mapOf("key" to key, "value" to value, "original" to original[key])
    }

    /**
     * 同一管理台的写入串行执行，确认期间被他人改过的值需要重新比对
     */
    suspend fun update(
        action: ConsoleCapabilities.Action, input: JsonNode, expected: JsonNode?
    ): JsonNode? = writes.withLock {
        if (expected != null) {
            val key = input.text("key", 512)
            require(expected.isString && key.startsWith("bot."))
            if (snapshot()[key] != expected.asString()) return@withLock null
        }
        action.run(input)
    }
}
