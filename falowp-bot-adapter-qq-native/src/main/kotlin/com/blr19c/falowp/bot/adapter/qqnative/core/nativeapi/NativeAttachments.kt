package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeMediaType
import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeReceivedPart
import com.blr19c.falowp.bot.system.resource.MediaMetadata
import com.blr19c.falowp.bot.system.resource.MediaResource
import com.blr19c.falowp.bot.system.resource.MediaSource
import tools.jackson.databind.JsonNode
import java.io.File
import java.net.URI
import java.nio.file.Path

/**
 * 将消息记录中的附件索引绑定到当前会话。原文、引用和转发共用同一个读取入口
 */
internal class NativeAttachments(
    private val media: NativeMedia,
    private val forwards: ForwardMedia,
    private val files: ForwardFiles,
    private val groupFiles: NativeGroupFiles
) {
    fun attachment(part: JsonNode): QQNativeReceivedPart.Attachment {
        val type = QQNativeMediaType.valueOf(part.s("kind").uppercase())
        val name = part.s("name")
        val size = part.l("size")
        val metadata = MediaMetadata(
            name = name.takeIf { it.isNotBlank() },
            size = size.takeIf { it > 0 },
            md5 = part.s("md5").takeIf { it.isNotBlank() }
        )
        val resource = deferred(metadata) {
            when {
                part.hasValue("packetFile") -> remote(files.resolve(part.path("packetFile")), metadata)
                part.hasValue("index") -> forwarded(part, "index", metadata)
                part.hasValue("locator") -> media.read(part.path("locator")).toFile()
                else -> archived(part.s("uri"), metadata)
            }
        }
        val thumbnail = when {
            part.hasValue("cover") -> deferred { forwarded(part, "cover", MediaMetadata()) }
            type == QQNativeMediaType.VIDEO && part.hasValue("locator") -> deferred {
                val path = media.videoThumbnail(part.path("locator")) { resource.toFile().toPath() }
                checkNotNull(path) { "视频封面不可用" }.toFile()
            }
            part.s("thumbnail").isNotBlank() -> deferred { archived(part.s("thumbnail"), MediaMetadata()) }
            else -> null
        }
        return QQNativeReceivedPart.Attachment(type, resource, part.s("id"), name, size, thumbnail)
    }

    fun groupFile(notice: JsonNode): MediaResource {
        val metadata = MediaMetadata(notice.s("name"), size = notice.l("size").takeIf { it > 0 })
        val parameters = j(obj("group_id" to notice.s("target"), "file_id" to notice.s("fileId")))
        return deferred(metadata) { remote(groupFiles.call("group_files_url", parameters).asString(), metadata) }
    }

    private suspend fun archived(value: String, metadata: MediaMetadata): File {
        val uri = URI(value)
        return if (uri.scheme == "file") media.archived(Path.of(uri)).toFile() else remote(value, metadata)
    }

    private suspend fun forwarded(part: JsonNode, key: String, metadata: MediaMetadata): File {
        val peer = Peer(part.i("chatType"), part.s("peerUid"))
        return remote(forwards.url(peer, part.s("kind"), part.path(key).binary()), metadata)
    }

    private suspend fun remote(url: String, metadata: MediaMetadata): File = MediaResource.url(url, metadata).toFile()

    private fun deferred(metadata: MediaMetadata = MediaMetadata(), loadFile: suspend () -> File): MediaResource =
        MediaResource.lazy(metadata, object : MediaSource {
            override fun checkActive() = media.checkActive()
            override suspend fun load() = loadFile()
        })
}
