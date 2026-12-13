@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.translate

import com.blr19c.falowp.bot.plugins.translate.capability.TranslateCapabilities
import com.blr19c.falowp.bot.system.plugin.PluginLifecycle
import com.blr19c.falowp.bot.system.plugin.PluginUtils

/**
 * 翻译工具
 * 配置路径:bot.plugin.translate
 */
@PluginUtils
object Translate : TranslateCapabilities(), PluginLifecycle {
    private val lock = Any()
    private var enabled = true
    private var client: TranslationClient? = null

    /**
     * 获取当前翻译客户端
     */
    private fun client(): TranslationClient = synchronized(lock) {
        check(enabled) { "翻译插件未启用" }
        client ?: TranslationClient(TranslateConfig.load()).also { client = it }
    }

    /**
     * 翻译文本
     */
    suspend fun translate(
        text: String,
        targetLanguage: String,
        sourceLanguage: String = "auto",
        sourceId: String? = null
    ): String =
        client().translate(text, targetLanguage, sourceLanguage, sourceId)

    /**
     * 翻译并返回实际来源及调用次数
     */
    suspend fun translate(request: TranslationRequest): TranslationResult = client().translate(request)

    /**
     * 获取来源运行状态
     */
    fun sources(): List<TranslationSourceStatus> = client().sources()

    /**
     * 重新加载配置并关闭旧客户端
     * 配置校验失败时保留当前客户端
     */
    fun reload() {
        val previous = synchronized(lock) {
            check(enabled) { "翻译插件未启用" }
            val replacement = TranslationClient(TranslateConfig.load())
            client.also { client = replacement }
        }
        previous?.close()
    }

    /**
     * 启用翻译工具
     */
    override suspend fun onEnable() {
        synchronized(lock) { enabled = true }
    }

    /**
     * 停用翻译工具并释放客户端
     */
    override suspend fun onDisable() {
        val previous = synchronized(lock) {
            enabled = false
            client.also { client = null }
        }
        previous?.close()
    }
}
