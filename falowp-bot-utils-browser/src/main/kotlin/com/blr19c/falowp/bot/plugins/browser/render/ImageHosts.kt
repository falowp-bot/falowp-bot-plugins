package com.blr19c.falowp.bot.plugins.browser.render

import java.net.URI

/**
 * 图片域名规则同时用于浏览器的内容安全策略及网络请求校验
 */
internal class ImageHosts(private val domains: Set<String>) {
    val offline = domains.isEmpty()
    val sources = domains.joinToString(" ") { "https://$it" }

    fun allows(url: URI): Boolean {
        if (url.scheme != "https" || url.port !in listOf(-1, 443) || url.userInfo != null) return false
        val host = url.host?.lowercase() ?: return false
        return domains.any {
            if (it.startsWith("*.")) host.endsWith(it.drop(1)) else host == it
        }
    }

    companion object {
        private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")

        fun normalize(domain: String): String {
            val normalized = domain.lowercase().trim()
            val name = normalized.removePrefix("*.")
            val labels = name.split('.')
            require(name.length <= 253 && labels.size >= 2 && labels.all(label::matches) &&
                    labels.last().all { it in 'a'..'z' }) { "图片域名无效:$domain" }
            return normalized
        }
    }
}
