package com.blr19c.falowp.bot.adapter.qqnative.ui.system

import com.blr19c.falowp.bot.system.plugin.PluginManagement
import com.blr19c.falowp.bot.system.web.webclient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.IOException
import java.lang.module.ModuleDescriptor.Version
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

private const val METADATA = "https://repo.maven.apache.org/maven2/com/blr19c/falowp/falowp-bot-system/maven-metadata.xml"
private val versionFormat = Regex("""\d+\.\d+\.\d+(?:[-.][A-Za-z0-9]+)*""")

/**
 * 优先读取框架自身的版本资源。旧版独立依赖可从文件名识别，合并包不使用宿主版本代替
 */
internal val systemVersion: String? by lazy {
    val type = PluginManagement::class.java
    val version = try {
        type.getResourceAsStream("/META-INF/falowp-bot-system.version")?.bufferedReader()?.use { it.readLine()?.trim() }
    } catch (_: IOException) {
        null
    }
    if (version != null && versionFormat.matches(version)) return@lazy version
    val name = type.protectionDomain.codeSource?.location?.path?.substringAfterLast('/') ?: return@lazy null
    name.takeIf { it.startsWith("falowp-bot-system-") && it.endsWith(".jar") }
        ?.removePrefix("falowp-bot-system-")?.removeSuffix(".jar")?.takeIf(versionFormat::matches)
}

internal enum class VersionStatus { CURRENT, UPDATE_AVAILABLE, AHEAD, UNKNOWN, UNAVAILABLE }

internal data class VersionCheck(val latest: String?, val checkedAt: Long) {
    val status = when {
        latest == null -> VersionStatus.UNAVAILABLE
        systemVersion == null -> VersionStatus.UNKNOWN
        else -> {
            val current = Version.parse(systemVersion)
            val published = Version.parse(latest)
            when {
                current < published -> VersionStatus.UPDATE_AVAILABLE
                current > published -> VersionStatus.AHEAD
                else -> VersionStatus.CURRENT
            }
        }
    }
}

/**
 * 登录后按需查询，多个会话共享结果。手动检查和失败重试至少间隔一分钟
 */
internal object SystemUpdates {
    private val mutex = Mutex()
    private var cached: VersionCheck? = null
    private var checked = TimeSource.Monotonic.markNow()

    suspend fun lookup(refresh: Boolean): VersionCheck = mutex.withLock {
        cached?.let { result ->
            val lifetime = if (refresh || result.latest == null) 1.minutes else 1.hours
            if (checked.elapsedNow() < lifetime) return@withLock result
        }
        val latest = try {
            withTimeoutOrNull(5000L) { latestVersion() }
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            null
        }
        checked = TimeSource.Monotonic.markNow()
        VersionCheck(latest, System.currentTimeMillis()).also { cached = it }
    }

    private suspend fun latestVersion(): String = webclient().prepareGet(METADATA).execute { response ->
        check(response.status == HttpStatusCode.OK)
        val limit = 64 * 1024
        val bytes = response.bodyAsChannel().readBuffer(limit + 1L).readByteArray()
        check(bytes.size in 1..limit)
        val xml = Jsoup.parse(bytes.decodeToString(), "", Parser.xmlParser())
        check(xml.selectFirst("metadata > groupId")?.text() == "com.blr19c.falowp")
        check(xml.selectFirst("metadata > artifactId")?.text() == "falowp-bot-system")
        val latest = xml.selectFirst("metadata > versioning > latest")?.text()
        checkNotNull(latest?.takeIf(versionFormat::matches))
    }
}
