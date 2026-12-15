package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.storage.NativeStorage
import com.blr19c.falowp.bot.adapter.qqnative.core.storage.StateRecord
import tools.jackson.databind.JsonNode
import java.security.MessageDigest
import java.util.UUID

private val compactGuid = Regex("([0-9a-fA-F]{8})([0-9a-fA-F]{4})([0-9a-fA-F]{4})([0-9a-fA-F]{4})([0-9a-fA-F]{12})")

/**
 * 仅在比对时忽略GUID大小写，传给NTQQ的值沿用已保存的格式
 */
private fun canonicalGuid(value: String): String {
    val compact = value.replace("-", "")
    return if (compactGuid.matches(compact)) compact.lowercase() else value
}

private fun formatGuid(value: String) =
    if (compactGuid.matches(value)) value.replace(compactGuid, "$1-$2-$3-$4-$5") else value

/**
 * 同一次启动的引擎、登录服务和消息会话共用设备快照
 */
internal class NativeDevice(
    val hostname: String,
    val release: String,
    val version: String,
    val arch: String,
    val hostNameAtStart: String,
    val hostRelease: String,
    val lastAccount: String,
    val savedGuid: String
) {
    private val appId = nativeAppId(version, arch)

    fun matchesGuid(nativeGuid: String) = savedGuid.isBlank() || canonicalGuid(savedGuid) == canonicalGuid(nativeGuid)

    /**
     * machineId由NTQQ管理，不能用设备GUID代替
     */
    fun clientConfig() = obj(
        "machineId" to "",
        "appid" to appId,
        "platVer" to release,
        "clientVer" to version
    )
}

/**
 * 设备记录沿用原有存储位置。设置只影响下一次启动，登录完成时合并最近登录的账号
 */
internal class NativeDeviceStore(private val record: StateRecord) {
    private var active: NativeDevice? = null
    private var snapshot = obj("ready" to false)
    private var revision = ""

    @Synchronized
    fun prepare(host: JsonNode): NativeDevice {
        val saved = read()
        val hostname = host.s("hostname")
        val release = host.s("release")
        check(hostname.isNotBlank() && release.isNotBlank()) { "无法读取宿主设备信息" }
        return NativeDevice(
            saved?.s("hostname") ?: hostname, saved?.s("release").orEmpty().ifBlank { release },
            host.s("version"), host.s("arch"), hostname, release,
            saved?.s("lastAccount").orEmpty(), saved?.s("guid").orEmpty()
        )
    }

    @Synchronized
    fun attach(device: NativeDevice, machineGuid: String): String {
        check(machineGuid.isNotBlank()) { "NTQQ 未提供设备标识" }
        val value = device.savedGuid.ifBlank { machineGuid }
        val saved = read()
        if (saved == null || saved.s("release").isBlank()) {
            save(device.hostname, device.release, value, device.lastAccount)
        }
        val guid = formatGuid(value)
        active = device
        revision = UUID.randomUUID().toString()
        snapshot = obj(
            "ready" to true, "revision" to revision,
            "hostname" to device.hostname, "release" to device.release,
            "hostNameAtStart" to device.hostNameAtStart, "hostRelease" to device.hostRelease,
            "nextHostname" to device.hostname, "nextRelease" to device.release,
            "version" to device.version, "arch" to device.arch,
            "fingerprint" to fingerprint(guid), "nativeFingerprint" to fingerprint(machineGuid),
            "guidMatches" to device.matchesGuid(machineGuid)
        )
        return guid
    }

    @Synchronized
    fun detach(device: NativeDevice) {
        if (active !== device) return
        active = null
        snapshot = obj("ready" to false)
    }

    @Synchronized
    fun rememberAccount(device: NativeDevice, account: String) {
        if (active !== device) return
        val saved = checkNotNull(read())
        if (saved.s("lastAccount") != account) {
            save(saved.s("hostname"), saved.s("release"), saved.s("guid"), account)
        }
    }

    @Synchronized
    fun view(): Map<String, Any?> = snapshot

    /**
     * 拒绝旧页面覆盖新设置，内核版本只能从当前宿主同步或撤回到本次启动值
     */
    @Synchronized
    fun update(expected: String, hostname: String, release: String): Boolean {
        val device = active ?: return false
        if (revision != expected) return false
        require(hostname.length in 1..64 && hostname.matches(Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} ._-]*")))
        require(release == device.release || release == device.hostRelease)
        val saved = checkNotNull(read())
        save(hostname, release, saved.s("guid"), saved.s("lastAccount"))
        revision = UUID.randomUUID().toString()
        snapshot = LinkedHashMap(snapshot).apply {
            put("revision", revision)
            put("nextHostname", hostname)
            put("nextRelease", release)
        }
        return true
    }

    private fun read(): JsonNode? = record.read()?.let {
        val value = mapper.readTree(it)
        check(value.i("version") == 1 && value.s("hostname").isNotBlank() && value.s("guid").isNotBlank()) {
            "设备记录不完整"
        }
        value
    }

    private fun save(hostname: String, release: String, guid: String, account: String) {
        val value = obj(
            "version" to 1, "hostname" to hostname, "release" to release,
            "guid" to guid, "lastAccount" to account.ifBlank { null }
        )
        record.write(mapper.writeValueAsBytes(value))
    }

    private fun fingerprint(value: String) =
        MessageDigest.getInstance("SHA-256").digest(canonicalGuid(value).toByteArray()).hex().take(16)

    companion object {
        val current by lazy {
            val storage = NativeStorage.current
            NativeDeviceStore(storage.record("falowp-device.json", storage.root.resolve("account/falowp-device.json")))
        }
    }
}
