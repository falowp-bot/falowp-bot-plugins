package com.blr19c.falowp.bot.plugins.s3.capability

import com.blr19c.falowp.bot.plugins.s3.S3
import com.blr19c.falowp.bot.plugins.s3.S3Client
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.system.capability.core.CapabilityException
import com.blr19c.falowp.bot.system.capability.core.CapabilityFailure.Reason
import com.blr19c.falowp.bot.system.web.serviceFailure
import software.amazon.awssdk.core.async.AsyncRequestBody
import software.amazon.awssdk.core.exception.ApiCallTimeoutException
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.services.s3.model.S3Exception
import java.time.Duration
import java.util.Base64
import java.util.UUID

/**
 * 只访问默认桶临时目录下的能力专用对象,不接受存储桶、文件路径和外部地址
 */
@CapabilityCategory("对象存储")
internal abstract class S3Capabilities {
    private val S3Client.prefix get() = temporaryPrefix + "capability/"

    private val objectId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

    /**
     * 仅在能力入口转换SDK异常,保留对象存储工具自身的异常约定
     */
    private suspend fun <T> storage(block: suspend S3Client.() -> T): T = try {
        block.invoke(S3.client())
    } catch (ex: S3Exception) {
        throw CapabilityException(serviceFailure(ex.statusCode()))
    } catch (_: ApiCallTimeoutException) {
        throw CapabilityException(Reason.SERVICE_TIMEOUT)
    } catch (_: SdkClientException) {
        throw CapabilityException(Reason.UNAVAILABLE)
    }

    private fun S3Client.objectKey(id: String): String {
        require(objectId.matches(id)) { "临时对象编号无效" }
        return prefix + id
    }

    @Capability(
        id = "s3.upload", name = "上传临时对象", desc = "上传不超过 5 MiB 的文件并返回随机对象编号。存储桶的生命周期规则决定何时清理文件",
        auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun uploadTemporary(
        @CapabilityParam("标准 Base64 编码，不含 data URI 前缀") base64: String
    ): String {
        val limit = 5 * 1024 * 1024
        require(base64.length in 1..((limit + 2) / 3 * 4)) { "临时对象过大或为空" }
        val bytes = Base64.getDecoder().decode(base64)
        require(bytes.size in 1..limit) { "临时对象过大或为空" }
        val id = UUID.randomUUID().toString()
        storage { putObject(objectKey(id), AsyncRequestBody.fromBytes(bytes)) }
        return id
    }

    @Capability(id = "s3.exists", name = "查询临时对象是否存在", auth = ApiAuth.ADMINISTRATOR, readOnly = true)
    suspend fun exists(@CapabilityParam("s3.upload 返回的对象编号") id: String): Boolean =
        storage { exists(objectKey(id)) }

    @Capability(id = "s3.metadata", name = "查询临时对象信息", auth = ApiAuth.ADMINISTRATOR, readOnly = true)
    suspend fun metadata(id: String): TemporaryObject = storage {
        val head = metadata(objectKey(id))
        TemporaryObject(id, head.contentLength(), head.contentType(), head.lastModified()?.toString())
    }

    @Capability(id = "s3.list", name = "分页查询能力上传的临时对象", auth = ApiAuth.ADMINISTRATOR, readOnly = true)
    suspend fun listTemporary(cursor: String? = null, limit: Int = 20): TemporaryPage = storage {
        require(limit in 1..100)
        val page = listObjects(prefix, cursor, limit)
        val items = page.contents().mapNotNull {
            if (!it.key().startsWith(prefix)) return@mapNotNull null
            val id = it.key().removePrefix(prefix)
            if (!objectId.matches(id)) return@mapNotNull null
            TemporaryObject(id, it.size(), null, it.lastModified()?.toString())
        }
        TemporaryPage(items, page.nextContinuationToken())
    }

    @Capability(
        id = "s3.downloadUrl", name = "签发临时下载地址", desc = "仅支持通过上传能力保存的对象，链接在有效期内可直接访问",
        auth = ApiAuth.ADMINISTRATOR
    )
    suspend fun downloadUrl(id: String, seconds: Long = 300): String = storage {
        require(seconds in 1..900) { "链接有效期为1到900秒" }
        val key = objectKey(id)
        if (!exists(key)) throw CapabilityException(Reason.NOT_FOUND)
        presignedGetUrl(key, minOf(Duration.ofSeconds(seconds), defaultPresignDuration))
    }
}

internal data class TemporaryObject(val id: String, val size: Long, val contentType: String?, val lastModified: String?)

internal data class TemporaryPage(val items: List<TemporaryObject>, val nextCursor: String?)
