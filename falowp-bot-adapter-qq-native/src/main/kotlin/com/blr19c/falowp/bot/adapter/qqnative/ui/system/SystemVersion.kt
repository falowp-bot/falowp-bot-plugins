package com.blr19c.falowp.bot.adapter.qqnative.ui.system

import com.blr19c.falowp.bot.system.systemVersion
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
import java.lang.module.ModuleDescriptor.Version
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private const val METADATA = "https://repo.maven.apache.org/maven2/com/blr19c/falowp/falowp-bot-system/maven-metadata.xml"
private val versionFormat = Regex("""\d+\.\d+\.\d+(?:[-.][A-Za-z0-9]+)*""")

internal enum class VersionStatus { CURRENT, UPDATE_AVAILABLE, AHEAD, UNKNOWN, UNAVAILABLE }

internal data class VersionCheck(
    val latest: String?,
    val checkedAt: Long,
    val lastKnown: String? = null,
    val retryAfterMillis: Long = 1.minutes.inWholeMilliseconds
) {
    val status: VersionStatus
        get() {
            val published = latest ?: return VersionStatus.UNAVAILABLE
            val installed = systemVersion()?.takeIf(versionFormat::matches) ?: return VersionStatus.UNKNOWN
            val comparison = Version.parse(installed).compareTo(Version.parse(published))
            return when {
                comparison < 0 -> VersionStatus.UPDATE_AVAILABLE
                comparison > 0 -> VersionStatus.AHEAD
                else -> VersionStatus.CURRENT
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
            val elapsed = checked.elapsedNow()
            if (elapsed < lifetime) {
                return@withLock result.copy(retryAfterMillis = (1.minutes - elapsed).inWholeMilliseconds.coerceAtLeast(0))
            }
        }
        val latest = try {
            withTimeoutOrNull(5.seconds) { latestVersion() }
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Exception) {
            null
        }
        checked = TimeSource.Monotonic.markNow()
        val lastKnown = if (latest == null) cached?.let { it.latest ?: it.lastKnown } else null
        VersionCheck(latest, System.currentTimeMillis(), lastKnown).also { cached = it }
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
