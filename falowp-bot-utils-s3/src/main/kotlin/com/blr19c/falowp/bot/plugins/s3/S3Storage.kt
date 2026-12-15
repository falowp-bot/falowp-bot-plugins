@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.s3

import com.blr19c.falowp.bot.system.resource.MediaResource
import software.amazon.awssdk.core.async.AsyncRequestBody
import software.amazon.awssdk.services.s3.model.*
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest
import java.io.File
import java.io.InputStream
import java.time.Duration

/**
 * 对象存储业务接口，不暴露凭证和客户端生命周期
 */
interface S3Storage {

    /**
     * 默认存储桶
     */
    val defaultBucket: String

    /**
     * 默认预签名有效期
     */
    val defaultPresignDuration: Duration

    /**
     * 上传字节并返回可访问URL
     */
    suspend fun uploadBytes(
        data: ByteArray,
        key: String,
        contentType: String = "application/octet-stream",
        metadata: Map<String, String> = emptyMap(),
        bucket: String = defaultBucket,
    ): String

    /**
     * 上传媒体并返回可访问URL，优先使用资源类型
     */
    suspend fun uploadResource(resource: MediaResource, key: String, bucket: String = defaultBucket): String

    /**
     * 上传文件并返回可访问URL，大文件由SDK自动分片
     */
    suspend fun uploadFile(
        file: File,
        key: String,
        contentType: String? = null,
        metadata: Map<String, String> = emptyMap(),
        bucket: String = defaultBucket,
    ): String

    /**
     * 上传输入流并返回可访问URL
     *
     * 接管并关闭输入流；长度未知时传null，由SDK分片读取，不使用available计算长度。
     */
    suspend fun uploadFile(
        input: InputStream,
        key: String,
        contentType: String = "application/octet-stream",
        contentLength: Long? = null,
        metadata: Map<String, String> = emptyMap(),
        bucket: String = defaultBucket,
    ): String

    /**
     * 上传对象并返回SDK响应，保留ETag和版本信息
     */
    suspend fun putObject(
        key: String,
        body: AsyncRequestBody,
        contentType: String = "application/octet-stream",
        metadata: Map<String, String> = emptyMap(),
        bucket: String = defaultBucket,
    ): PutObjectResponse

    /**
     * 下载对象到内存，适合小文件
     */
    suspend fun downloadBytes(key: String, bucket: String = defaultBucket): ByteArray

    /**
     * 下载对象到文件，目标文件必须不存在
     */
    suspend fun downloadFile(key: String, file: File, bucket: String = defaultBucket): GetObjectResponse

    /**
     * 查询对象元数据
     */
    suspend fun metadata(key: String, bucket: String = defaultBucket): HeadObjectResponse

    /**
     * 判断对象是否存在，仅将404作为不存在，权限和网络错误继续抛出
     */
    suspend fun exists(key: String, bucket: String = defaultBucket): Boolean

    /**
     * 分页查询对象，下一页传入响应中的nextContinuationToken
     */
    suspend fun listObjects(
        prefix: String = "",
        continuationToken: String? = null,
        maxKeys: Int = 1000,
        delimiter: String? = null,
        bucket: String = defaultBucket,
    ): ListObjectsV2Response

    /**
     * 删除对象，版本桶可指定版本；未指定版本时遵循S3删除标记语义
     */
    suspend fun deleteObject(key: String, versionId: String? = null, bucket: String = defaultBucket): DeleteObjectResponse

    /**
     * 批量删除对象，每次最多1000个；调用方必须检查响应中的errors处理部分失败
     */
    suspend fun deleteObjects(keys: Collection<String>, bucket: String = defaultBucket): DeleteObjectsResponse

    /**
     * 复制对象，支持跨桶复制，大对象由SDK自动分片复制
     */
    suspend fun copyObject(
        sourceKey: String,
        targetKey: String,
        sourceBucket: String = defaultBucket,
        targetBucket: String = defaultBucket,
    ): CopyObjectResponse

    /**
     * 获取可访问URL，默认桶配置publicUrl时使用公开地址，否则生成预签名下载地址
     */
    fun objectUrl(key: String, bucket: String = defaultBucket): String

    /**
     * 生成预签名下载地址，默认有效期读取配置
     */
    fun presignedGetUrl(key: String, duration: Duration = defaultPresignDuration, bucket: String = defaultBucket): String

    /**
     * 生成预签名上传请求，上传方必须同时发送返回的signedHeaders
     */
    fun presignedPutObject(
        key: String,
        contentType: String = "application/octet-stream",
        duration: Duration = defaultPresignDuration,
        bucket: String = defaultBucket,
    ): PresignedPutObjectRequest

    /**
     * 设置默认桶临时前缀的保留天数，保留其他生命周期规则
     *
     * 需要桶生命周期读写权限；按天异步清理，版本桶同时清理过期的非当前版本。
     */
    suspend fun configureTemporaryCleanup(retentionDays: Int)

    /**
     * 生成临时对象键，避免同名覆盖；对象过期清理由服务端生命周期规则负责
     */
    fun temporaryKey(suffix: String = ""): String

    /**
     * 上传临时媒体并返回可访问URL
     */
    suspend fun uploadTemporaryResource(resource: MediaResource): String
}
