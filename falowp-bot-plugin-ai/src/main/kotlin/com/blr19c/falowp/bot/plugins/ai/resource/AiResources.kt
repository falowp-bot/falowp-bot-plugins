package com.blr19c.falowp.bot.plugins.ai.resource

import com.blr19c.falowp.bot.plugins.ai.AiRuntime
import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Duration.Companion.seconds

/**
 * 将消息中的媒体内容转换为可下载附件或未传输提示
 */
internal object AiResources {
    private val transfers = Semaphore(8)

    fun hasAttachments(message: ReceiveMessage): Boolean =
        message.content.let { (val image, val voice, val video, val file) ->
            image.isNotEmpty() || voice != null || video != null || file.isNotEmpty()
        }

    suspend fun prepare(message: ReceiveMessage): AiResourceMessage = coroutineScope {
        AiRuntime.configure()
        (val image, val voice, val video, val file, val text = message) = message.content
        val sources = buildList {
            image.forEachIndexed { index, (val info) ->
                add(
                    AiResourceSource(
                        "image",
                        "图片${index + 1}",
                        info
                    )
                )
            }
            voice?.let { (val src) -> add(AiResourceSource("voice", "语音", src.toString())) }
            video?.let { (val src, val size) -> add(AiResourceSource("video", "视频", src.toString(), size)) }
            file.forEach { (val name, val src, val size) ->
                add(
                    AiResourceSource(
                        "file",
                        name,
                        src.toString(),
                        size
                    )
                )
            }
        }
        val maxBytes = AiConfig.resourceMaxBytes()
        val lifetime = AiConfig.resourceCacheMillis()
        val results = sources.take(32).map { source ->
            async {
                withTimeoutOrNull(5.seconds) {
                    transfers.withPermit {
                        try {
                            val size = AiResourceLoader.size(source, maxBytes)
                            AiResourceCache.register(source, size, maxBytes, lifetime) to null
                        } catch (ex: CancellationException) {
                            throw ex
                        } catch (ex: ResourceRejected) {
                            null to "[${source.name.take(128)}: ${ex.message}]"
                        } catch (_: Exception) {
                            null to "[${source.name.take(128)}: 附件不可用,未传输]"
                        }
                    }
                } ?: (null to "[${source.name.take(128)}: 附件大小检查超时,未传输]")
            }
        }.awaitAll()
        val notices = results.mapNotNull { [_, notice] -> notice } +
                if (sources.size > 32) listOf("[附件超过32个,其余未传输]") else emptyList()
        AiResourceMessage(
            (listOf(text) + notices).filter { it.isNotBlank() }.joinToString("\n"),
            results.mapNotNull { [attachment, _] -> attachment }
        )
    }

    suspend fun read(id: String): AiResourceData? = AiResourceCache.read(id)
    suspend fun clear() = AiResourceCache.clear()
}
