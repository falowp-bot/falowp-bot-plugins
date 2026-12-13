package com.blr19c.falowp.bot.plugins.translate

import com.blr19c.falowp.bot.system.config
import tools.jackson.databind.JsonNode
import java.net.URI
import java.util.*

/**
 * 翻译来源配置
 * key对应API Key、百度APP ID或阿里云AccessKey ID
 * secret仅用于百度和阿里云
 */
class TranslationSourceConfig(
    val id: String,
    val provider: TranslationProvider,
    val key: String,
    val secret: String = "",
    val region: String = "",
    val securityToken: String = "",
    val endpoint: String = defaultEndpoint(provider),
    val maxCharacters: Int = if (provider == TranslationProvider.BAIDU) 1000 else 5000,
    val maxUtf8Bytes: Int = if (provider == TranslationProvider.BAIDU) 6000 else 100_000,
    val minIntervalMillis: Long = if (provider == TranslationProvider.BAIDU) 1000 else 100,
    val maxConcurrentRequests: Int = 2,
    val sourceLanguages: Set<String> = emptySet(),
    val targetLanguages: Set<String> = emptySet(),
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "翻译来源id只能包含字母、数字、下划线和短横线" }
        require(key.isNotBlank() && key.none { it == '\r' || it == '\n' }) { "翻译来源$id 缺少或包含非法key" }
        require(provider !in setOf(TranslationProvider.BAIDU, TranslationProvider.ALIYUN) || secret.isNotBlank()) {
            "翻译来源$id 缺少secret"
        }
        require(region.none { it == '\r' || it == '\n' } && securityToken.none { it == '\r' || it == '\n' }) {
            "翻译来源$id 的region或securityToken包含换行符"
        }
        val uri = try {
            URI(endpoint)
        } catch (_: Exception) {
            throw IllegalArgumentException("翻译来源$id 的endpoint无效")
        }
        require(
            uri.host != null && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                    (uri.scheme == "https" || uri.scheme == "http" && uri.host in setOf(
                        "localhost",
                        "127.0.0.1",
                        "[::1]"
                    ))
        ) {
            "翻译来源$id 的endpoint必须为不带凭证、查询参数和片段的HTTPS地址，本机调试可使用HTTP"
        }
        require(maxCharacters in 1..50_000 && maxUtf8Bytes in 1..1_000_000) { "翻译来源$id 的文本长度限制无效" }
        require(minIntervalMillis in 0..60_000 && maxConcurrentRequests in 1..100) { "翻译来源$id 的限流配置无效" }
        (sourceLanguages + targetLanguages).forEach(::normalizeLanguage)
        require(targetLanguages.none { normalizeLanguage(it) == "auto" }) { "目标语言不能为auto" }
    }

    companion object {
        /**
         * 获取来源默认接口地址
         */
        fun defaultEndpoint(provider: TranslationProvider): String = when (provider) {
            TranslationProvider.MICROSOFT -> "https://api.cognitive.microsofttranslator.com/translate"
            TranslationProvider.BAIDU -> "https://fanyi-api.baidu.com/api/trans/vip/translate"
            TranslationProvider.ALIYUN -> "https://mt.cn-hangzhou.aliyuncs.com/"
            TranslationProvider.GOOGLE -> "https://translation.googleapis.com/language/translate/v2"
        }
    }
}

/**
 * 翻译路由配置
 * 总超时包含排队、限流等待、重试和来源切换
 */
class TranslateConfig(
    val sources: List<TranslationSourceConfig>,
    val routing: TranslationRouting = TranslationRouting.PRIORITY,
    val failover: Boolean = true,
    val retriesPerSource: Int = 1,
    val maxAttempts: Int = 6,
    val requestTimeoutMillis: Long = 10_000,
    val totalTimeoutMillis: Long = 30_000,
    val baseDelayMillis: Long = 300,
    val maxDelayMillis: Long = 3000,
    val failureThreshold: Int = 3,
    val cooldownMillis: Long = 30_000,
    val quotaCooldownMillis: Long = 3_600_000,
    val maxCharacters: Int = 5000,
) {
    init {
        require(sources.size <= 32 && sources.map { it.id }
            .distinct().size == sources.size) { "翻译来源id必须唯一且最多32个" }
        require(retriesPerSource in 0..5 && maxAttempts in 1..32) { "翻译重试次数配置无效" }
        require(requestTimeoutMillis in 100..120_000 && totalTimeoutMillis in requestTimeoutMillis..600_000) { "翻译超时配置无效" }
        require(baseDelayMillis in 1..30_000 && maxDelayMillis in baseDelayMillis..60_000) { "翻译退避时间配置无效" }
        require(failureThreshold in 1..100 && cooldownMillis in 1..86_400_000 && quotaCooldownMillis in 1..604_800_000) { "翻译冷却配置无效" }
        require(maxCharacters in 1..50_000) { "翻译文本长度限制无效" }
    }

    companion object {
        /**
         * 读取翻译插件配置
         */
        internal fun load(): TranslateConfig = parse(config("bot.plugin.translate").toJsonNode())

        /**
         * 解析并校验配置,跳过禁用来源
         */
        fun parse(root: JsonNode): TranslateConfig {
            fun JsonNode.text(key: String, default: String = ""): String {
                val value = get(key) ?: return default
                require(value.isString) { "翻译配置$key 必须为字符串" }
                return value.asString()
            }

            fun JsonNode.number(key: String, default: Long): Long {
                val value = get(key) ?: return default
                require(value.isIntegralNumber && value.canConvertToLong()) { "翻译配置$key 必须为整数" }
                return value.asLong()
            }

            fun JsonNode.flag(key: String, default: Boolean): Boolean {
                val value = get(key) ?: return default
                require(value.isBoolean) { "翻译配置$key 必须为布尔值" }
                return value.asBoolean()
            }

            fun JsonNode.languages(key: String): Set<String> {
                val value = get(key) ?: return emptySet()
                require(value.isArray && value.all { it.isString }) { "翻译配置$key 必须为语言代码数组" }
                return value.toList().map { normalizeLanguage(it.asString()) }.toSet()
            }

            fun JsonNode.integer(key: String, default: Int): Int {
                val value = number(key, default.toLong())
                require(value in Int.MIN_VALUE..Int.MAX_VALUE) { "翻译配置$key 超出整数范围" }
                return value.toInt()
            }
            require(root.isObject || root.isMissingNode || root.isNull) { "translate配置必须为对象" }
            val entries = root.get("sources")
            require(entries == null || entries.isArray) { "translate.sources必须为数组" }
            val sources = entries?.mapNotNull { entry ->
                require(entry.isObject) { "翻译来源必须为对象" }
                if (!entry.flag("enabled", true)) return@mapNotNull null
                val provider = TranslationProvider.valueOf(entry.text("provider").uppercase(Locale.ROOT))
                TranslationSourceConfig(
                    id = entry.text("id"),
                    provider = provider,
                    key = entry.text("key"),
                    secret = entry.text("secret"),
                    region = entry.text("region"),
                    securityToken = entry.text("securityToken"),
                    endpoint = entry.text("endpoint", TranslationSourceConfig.defaultEndpoint(provider)),
                    maxCharacters = entry.integer(
                        "maxCharacters",
                        if (provider == TranslationProvider.BAIDU) 1000 else 5000
                    ),
                    maxUtf8Bytes = entry.integer(
                        "maxUtf8Bytes",
                        if (provider == TranslationProvider.BAIDU) 6000 else 100_000
                    ),
                    minIntervalMillis = entry.number(
                        "minIntervalMillis",
                        if (provider == TranslationProvider.BAIDU) 1000 else 100
                    ),
                    maxConcurrentRequests = entry.integer("maxConcurrentRequests", 2),
                    sourceLanguages = entry.languages("sourceLanguages"),
                    targetLanguages = entry.languages("targetLanguages"),
                )
            }.orEmpty()
            return TranslateConfig(
                sources = sources,
                routing = TranslationRouting.valueOf(root.text("routing", "PRIORITY").uppercase(Locale.ROOT)),
                failover = root.flag("failover", true),
                retriesPerSource = root.integer("retriesPerSource", 1),
                maxAttempts = root.integer("maxAttempts", 6),
                requestTimeoutMillis = root.number("requestTimeoutMillis", 10_000),
                totalTimeoutMillis = root.number("totalTimeoutMillis", 30_000),
                baseDelayMillis = root.number("baseDelayMillis", 300),
                maxDelayMillis = root.number("maxDelayMillis", 3000),
                failureThreshold = root.integer("failureThreshold", 3),
                cooldownMillis = root.number("cooldownMillis", 30_000),
                quotaCooldownMillis = root.number("quotaCooldownMillis", 3_600_000),
                maxCharacters = root.integer("maxCharacters", 5000),
            )
        }
    }
}
