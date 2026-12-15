package com.blr19c.falowp.bot.plugins.ai.resource

import com.blr19c.falowp.bot.system.resource.MediaResource

internal data class AiResourceSource(val type: String, val name: String, val resource: MediaResource)

internal class ResourceRejected(message: String) : IllegalStateException(message)

internal data class AiResource(
    val id: String,
    val type: String,
    val name: String,
    val size: Long,
    val expiresAt: Long
) {
    val downloadPath: String get() = "/ai/resources/$id"
}

internal class AiResourceData(val bytes: ByteArray, val mimeType: String)
internal data class AiResourceMessage(val text: String, val attachments: List<AiResource>)

internal fun resourceTooLarge(maxBytes: Long) = ResourceRejected("文件大于${maxBytes / 1024.0 / 1024}MiB,不传输")
