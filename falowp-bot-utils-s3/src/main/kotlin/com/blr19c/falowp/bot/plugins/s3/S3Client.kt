@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.s3

import com.blr19c.falowp.bot.system.resource.MediaResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import software.amazon.awssdk.auth.credentials.*
import software.amazon.awssdk.core.async.AsyncRequestBody
import software.amazon.awssdk.core.async.AsyncResponseTransformer
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3AsyncClient
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.*
import software.amazon.awssdk.services.s3.presigner.S3Presigner
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest
import software.amazon.awssdk.utils.http.SdkHttpUtils
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.URLConnection
import java.nio.file.Files
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 对象存储客户端
 *
 * 复用AWS异步客户端和预签名器，支持自动分片上传；独立创建的实例需在使用结束后关闭。
 */
class S3Client(private val config: S3Config) : S3Storage, Closeable {

    internal val temporaryPrefix = config.temporaryPrefix.trimEnd('/') + "/"

    override val defaultBucket: String
        get() = config.bucket

    override val defaultPresignDuration: Duration
        get() = config.presignDuration

    private val credentials = if (config.accessKey == null) {
        DefaultCredentialsProvider.builder().build()
    } else {
        val value = config.sessionToken?.let {
            AwsSessionCredentials.create(config.accessKey, requireNotNull(config.secretKey), it)
        } ?: AwsBasicCredentials.create(config.accessKey, requireNotNull(config.secretKey))
        StaticCredentialsProvider.create(value)
    }
    private val serviceConfiguration = S3Configuration.builder().pathStyleAccessEnabled(config.pathStyle).build()
    private val inputExecutor = Executors.newCachedThreadPool { task ->
        Thread(task, "falowp-s3-input").apply { isDaemon = true }
    }
    private val sdkDelegate = lazy {
        val builder = S3AsyncClient.builder()
            .credentialsProvider(credentials)
            .serviceConfiguration(serviceConfiguration)
            .httpClientBuilder(KtorCioAsyncHttpClient.builder())
            .multipartEnabled(true)
            .overrideConfiguration { it.apiCallTimeout(Duration.ofMinutes(10)) }
        config.region?.let { builder.region(Region.of(it)) }
        config.endpoint?.let { builder.endpointOverride(URI(it)) }
        builder.build()
    }
    private val sdk by sdkDelegate
    private val presignerDelegate = lazy {
        val builder = S3Presigner.builder()
            .credentialsProvider(credentials)
            .serviceConfiguration(serviceConfiguration)
        config.region?.let { builder.region(Region.of(it)) }
        config.endpoint?.let { builder.endpointOverride(URI(it)) }
        builder.build()
    }
    private val presigner by presignerDelegate
    @Volatile
    private var closed = false

    /**
     * 上传字节并返回可访问URL
     */
    override suspend fun uploadBytes(
        data: ByteArray,
        key: String,
        contentType: String,
        metadata: Map<String, String>,
        bucket: String,
    ): String {
        putObject(key, AsyncRequestBody.fromBytes(data), contentType, metadata, bucket)
        return objectUrl(key, bucket)
    }

    /**
     * 上传媒体并返回可访问URL，优先使用资源类型
     */
    override suspend fun uploadResource(resource: MediaResource, key: String, bucket: String): String {
        val file = resource.toFile()
        val contentType = resource.metadata.contentType ?: withContext(Dispatchers.IO) {
            file.inputStream().buffered().use { URLConnection.guessContentTypeFromStream(it) }
        }
        return uploadFile(file, key, contentType, bucket = bucket)
    }

    /**
     * 上传文件并返回可访问URL，大文件由SDK自动分片
     */
    override suspend fun uploadFile(
        file: File,
        key: String,
        contentType: String?,
        metadata: Map<String, String>,
        bucket: String,
    ): String {
        val type = contentType ?: withContext(Dispatchers.IO) { Files.probeContentType(file.toPath()) }
            ?: "application/octet-stream"
        putObject(key, AsyncRequestBody.fromFile(file), type, metadata, bucket)
        return objectUrl(key, bucket)
    }

    /**
     * 上传输入流并返回可访问URL
     *
     * 接管并关闭输入流；长度未知时传null，由SDK分片读取，不使用available计算长度。
     */
    override suspend fun uploadFile(
        input: InputStream,
        key: String,
        contentType: String,
        contentLength: Long?,
        metadata: Map<String, String>,
        bucket: String,
    ): String {
        return input.use {
            require(contentLength == null || contentLength >= 0) { "输入流长度不能小于0" }
            putObject(key, AsyncRequestBody.fromInputStream(it, contentLength, inputExecutor), contentType, metadata, bucket)
            objectUrl(key, bucket)
        }
    }

    /**
     * 上传对象并返回SDK响应，保留ETag和版本信息
     */
    override suspend fun putObject(
        key: String,
        body: AsyncRequestBody,
        contentType: String,
        metadata: Map<String, String>,
        bucket: String,
    ): PutObjectResponse {
        checkOpen()
        val request = PutObjectRequest.builder()
            .bucket(bucket)
            .key(key)
            .contentType(contentType)
            .metadata(metadata)
            .build()
        return sdk.putObject(request, body).await()
    }

    /**
     * 下载对象到内存，适合小文件
     */
    override suspend fun downloadBytes(key: String, bucket: String): ByteArray {
        checkOpen()
        val request = GetObjectRequest.builder().bucket(bucket).key(key).build()
        return sdk.getObject(request, AsyncResponseTransformer.toBytes()).await().asByteArray()
    }

    /**
     * 下载对象到文件，目标文件必须不存在
     */
    override suspend fun downloadFile(key: String, file: File, bucket: String): GetObjectResponse {
        checkOpen()
        val request = GetObjectRequest.builder().bucket(bucket).key(key).build()
        return sdk.getObject(request, AsyncResponseTransformer.toFile(file.toPath())).await()
    }

    /**
     * 查询对象元数据
     */
    override suspend fun metadata(key: String, bucket: String): HeadObjectResponse {
        checkOpen()
        return sdk.headObject { it.bucket(bucket).key(key) }.await()
    }

    /**
     * 判断对象是否存在，仅将404作为不存在，权限和网络错误继续抛出
     */
    override suspend fun exists(key: String, bucket: String): Boolean {
        return try {
            metadata(key, bucket)
            true
        } catch (ex: S3Exception) {
            if (ex.statusCode() == 404) false else throw ex
        }
    }

    /**
     * 分页查询对象，下一页传入响应中的nextContinuationToken
     */
    override suspend fun listObjects(
        prefix: String,
        continuationToken: String?,
        maxKeys: Int,
        delimiter: String?,
        bucket: String,
    ): ListObjectsV2Response {
        checkOpen()
        require(maxKeys in 1..1000) { "每页数量必须在1到1000之间" }
        return sdk.listObjectsV2 {
            it.bucket(bucket)
                .prefix(prefix)
                .continuationToken(continuationToken)
                .maxKeys(maxKeys)
                .delimiter(delimiter)
        }.await()
    }

    /**
     * 删除对象，版本桶可指定版本；未指定版本时遵循S3删除标记语义
     */
    override suspend fun deleteObject(key: String, versionId: String?, bucket: String): DeleteObjectResponse {
        checkOpen()
        return sdk.deleteObject { it.bucket(bucket).key(key).versionId(versionId) }.await()
    }

    /**
     * 批量删除对象，每次最多1000个；调用方必须检查响应中的errors处理部分失败
     */
    override suspend fun deleteObjects(keys: Collection<String>, bucket: String): DeleteObjectsResponse {
        checkOpen()
        require(keys.size in 1..1000) { "批量删除数量必须在1到1000之间" }
        val objects = keys.map { ObjectIdentifier.builder().key(it).build() }
        return sdk.deleteObjects {
            it.bucket(bucket).delete(Delete.builder().objects(objects).build())
        }.await()
    }

    /**
     * 复制对象，支持跨桶复制，大对象由SDK自动分片复制
     */
    override suspend fun copyObject(
        sourceKey: String,
        targetKey: String,
        sourceBucket: String,
        targetBucket: String,
    ): CopyObjectResponse {
        checkOpen()
        return sdk.copyObject {
            it.sourceBucket(sourceBucket)
                .sourceKey(sourceKey)
                .destinationBucket(targetBucket)
                .destinationKey(targetKey)
        }.await()
    }

    /**
     * 获取可访问URL，默认桶配置publicUrl时使用公开地址，否则生成预签名下载地址
     */
    override fun objectUrl(key: String, bucket: String): String {
        checkOpen()
        if (bucket == config.bucket && config.publicUrl != null) {
            return config.publicUrl.trimEnd('/') + "/" + SdkHttpUtils.urlEncodeIgnoreSlashes(key)
        }
        return presignedGetUrl(key, bucket = bucket)
    }

    /**
     * 生成预签名下载地址，默认有效期读取配置
     */
    override fun presignedGetUrl(key: String, duration: Duration, bucket: String): String {
        checkOpen()
        return presigner.presignGetObject {
            it.signatureDuration(duration)
                .getObjectRequest { request -> request.bucket(bucket).key(key) }
        }.url().toExternalForm()
    }

    /**
     * 生成预签名上传请求，上传方必须同时发送返回的signedHeaders
     */
    override fun presignedPutObject(
        key: String,
        contentType: String,
        duration: Duration,
        bucket: String,
    ): PresignedPutObjectRequest {
        checkOpen()
        return presigner.presignPutObject {
            it.signatureDuration(duration)
                .putObjectRequest { request -> request.bucket(bucket).key(key).contentType(contentType) }
        }
    }

    /**
     * 设置默认桶临时前缀的保留天数，仅更新本模块管理的规则
     */
    override suspend fun configureTemporaryCleanup(retentionDays: Int) {
        checkOpen()
        require(retentionDays > 0) { "临时对象保留天数必须大于0" }
        val prefix = temporaryPrefix
        val ruleId = "falowp-bot-temporary-" + UUID.nameUUIDFromBytes(prefix.toByteArray(Charsets.UTF_8))
        val rule = LifecycleRule.builder()
            .id(ruleId)
            .status(ExpirationStatus.ENABLED)
            .filter { it.prefix(prefix) }
            .expiration { it.days(retentionDays) }
            .noncurrentVersionExpiration { it.noncurrentDays(retentionDays) }
            .build()
        val existing = try {
            sdk.getBucketLifecycleConfiguration { it.bucket(config.bucket) }.await()
        } catch (ex: S3Exception) {
            if (ex.awsErrorDetails()?.errorCode() != "NoSuchLifecycleConfiguration") throw ex
            null
        }
        val rules = existing?.rules().orEmpty()
        if (rules.any { it == rule }) return
        val updatedRules = rules.filterNot { it.id() == ruleId } + rule
        sdk.putBucketLifecycleConfiguration {
            it.bucket(config.bucket)
                .lifecycleConfiguration { lifecycle -> lifecycle.rules(updatedRules) }
            existing?.transitionDefaultMinimumObjectSize()?.let(it::transitionDefaultMinimumObjectSize)
        }.await()
    }

    /**
     * 生成临时对象键，避免同名覆盖；对象过期清理由服务端生命周期规则负责
     */
    override fun temporaryKey(suffix: String): String {
        checkOpen()
        require(!suffix.contains('/') && !suffix.contains('\\')) { "临时对象后缀不能包含路径" }
        return temporaryPrefix + UUID.randomUUID() + suffix
    }

    /**
     * 上传临时媒体并返回可访问URL
     */
    override suspend fun uploadTemporaryResource(resource: MediaResource): String {
        return uploadResource(resource, temporaryKey())
    }

    /**
     * 校验客户端状态
     */
    private fun checkOpen() {
        check(!closed) { "对象存储客户端已关闭" }
    }

    /**
     * 关闭客户端、预签名器和输入流线程池
     */
    override fun close() {
        if (closed) return
        closed = true
        try {
            if (sdkDelegate.isInitialized()) sdk.close()
        } finally {
            try {
                if (presignerDelegate.isInitialized()) presigner.close()
            } finally {
                inputExecutor.shutdownNow()
                (credentials as? AutoCloseable)?.close()
            }
        }
    }
}
