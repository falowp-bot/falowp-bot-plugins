package com.blr19c.falowp.bot.plugins.ai

import com.blr19c.falowp.bot.system.expand.ensureNotCancelled
import com.blr19c.falowp.bot.system.pluginConfigProperty
import com.blr19c.falowp.bot.system.readPluginResource

/**
 * AI 系统提示词预设加载器
 */
internal object AiPromptPreset {

    suspend fun systemPrompt(): String {
        val content = loadResource() ?: pluginConfigProperty("systemPrompt")

        return content.trim().also {
            require(it.isNotBlank()) { "AI系统提示词不能为空" }
        }
    }

    private suspend fun loadResource(): String? = try {
        readPluginResource(PRESET_FILE) { inputStream ->
            inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: IllegalStateException) {
        e.ensureNotCancelled()
        null
    }

    private const val PRESET_FILE = "system-prompt.txt"
}
