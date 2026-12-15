package com.blr19c.falowp.bot.plugins.s3

import com.blr19c.falowp.bot.system.configProperty
import java.net.URI
import java.time.Duration

/**
 * 对象存储配置
 */
class S3Config(
    /**
     * 默认存储桶
     */
    val bucket: String,
    /**
     * 区域，未指定时使用AWS默认区域提供链
     */
    val region: String? = null,
    /**
     * 自定义服务地址，AWS S3可不填写
     */
    val endpoint: String? = null,
    /**
     * 访问密钥，未指定时使用AWS默认凭证提供链
     */
    val accessKey: String? = null,
    /**
     * 秘密访问密钥
     */
    val secretKey: String? = null,
    /**
     * 临时凭证令牌
     */
    val sessionToken: String? = null,
    /**
     * 是否使用路径式桶寻址
     */
    val pathStyle: Boolean = false,
    /**
     * 默认桶的公开访问根地址，包含桶映射
     */
    val publicUrl: String? = null,
    /**
     * 预签名链接有效期
     */
    val presignDuration: Duration = Duration.ofHours(1),
    /**
     * 临时对象前缀，清理由存储桶生命周期规则负责
     */
    val temporaryPrefix: String = "temporary/",
    /**
     * 临时对象保留天数，未配置时不修改桶生命周期
     */
    val temporaryRetentionDays: Int? = null,
    /**
     * 是否注册为默认媒体存储
     */
    val registerMediaStorage: Boolean = false,
) {

    init {
        require(bucket.isNotBlank()) { "存储桶不能为空" }
        require((accessKey == null) == (secretKey == null)) { "accessKey和secretKey必须同时配置" }
        require(accessKey == null || accessKey.isNotBlank() && !secretKey.isNullOrBlank()) { "访问密钥不能为空" }
        require(sessionToken == null || accessKey != null) { "sessionToken需要配置访问密钥" }
        require(!presignDuration.isNegative && !presignDuration.isZero && presignDuration <= Duration.ofDays(7)) {
            "预签名有效期必须大于0且不超过7天"
        }
        require(temporaryRetentionDays == null || temporaryRetentionDays > 0) { "临时对象保留天数必须大于0" }
        require(temporaryPrefix.trim('/').isNotBlank()) { "临时对象前缀不能为空或根路径" }
        endpoint?.let { validateUrl(it) }
        publicUrl?.let { validateUrl(it) }
    }

    companion object {

        /**
         * 读取当前插件配置
         */
        internal fun load(): S3Config {
            fun optional(key: String): String? {
                return configProperty("bot.plugin.s3.$key") { "" }.takeIf { it.isNotBlank() }
            }
            return S3Config(
                bucket = configProperty("bot.plugin.s3.bucket"),
                region = optional("region"),
                endpoint = optional("endpoint"),
                accessKey = optional("accessKey"),
                secretKey = optional("secretKey"),
                sessionToken = optional("sessionToken"),
                pathStyle = configProperty("bot.plugin.s3.pathStyle") { "false" }.toBooleanStrict(),
                publicUrl = optional("publicUrl"),
                presignDuration = Duration.ofSeconds(configProperty("bot.plugin.s3.presignExpiresSeconds") { "3600" }.toLong()),
                temporaryPrefix = configProperty("bot.plugin.s3.temporaryPrefix") { "temporary/" },
                temporaryRetentionDays = optional("temporaryRetentionDays")?.toInt(),
                registerMediaStorage = configProperty("bot.plugin.s3.registerMediaStorage") { "false" }.toBooleanStrict(),
            )
        }

        /**
         * 校验服务地址
         */
        private fun validateUrl(value: String) {
            val uri = URI(value)
            require(
                uri.scheme in setOf("http", "https") && uri.host != null &&
                        uri.userInfo == null && uri.query == null && uri.fragment == null
            ) { "对象存储地址必须是HTTP(S)地址" }
        }
    }
}
