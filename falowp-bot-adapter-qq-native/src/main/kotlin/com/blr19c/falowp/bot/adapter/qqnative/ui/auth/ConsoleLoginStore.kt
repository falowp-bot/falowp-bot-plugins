package com.blr19c.falowp.bot.adapter.qqnative.ui.auth

import com.blr19c.falowp.bot.adapter.qqnative.core.transport.qqDataDirectory
import com.blr19c.falowp.bot.system.json.Json
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal data class LoginCredential(
    val id: String,
    val kind: String,
    val name: String,
    val role: ConsoleRole,
    val subject: String,
    val origin: String,
    val key: PasskeyData? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val permissions: ConsolePermissions = ConsolePermissions(),
    val ownerVerification: Boolean = false
)

internal class OAuthApp(val clientId: String, val secret: String, val origin: String, val enabled: Boolean)

internal data class LoginPolicy(val minutes: Int = 30, val idle: Int = 0, val passkeys: Boolean = true)

internal data class LoginSettings(
    val app: OAuthApp? = null,
    val credentials: List<LoginCredential> = emptyList(),
    val policy: LoginPolicy = LoginPolicy()
)

/**
 * 登录资料独立加密保存。管理密码轮换后旧绑定不可用，需所有者显式重置
 * 所有读写均在ConsoleLogin的临界区内完成
 */
internal class ConsoleLoginStore {
    private val file = qqDataDirectory().resolve("console-login.v1")
    private var current: LoginSettings? = null
    private var fingerprint: ByteArray? = null
    private lateinit var key: SecretKeySpec
    private lateinit var salt: ByteArray

    fun read(password: String): LoginSettings? {
        val hash = digest(password)
        if (MessageDigest.isEqual(hash, fingerprint)) return current
        val bytes = if (Files.exists(file)) Files.readAllBytes(file) else null
        val settings = if (bytes == null) LoginSettings() else if (bytes.size < 44) null else try {
            derive(password, bytes.copyOfRange(0, 16))
            val decrypted = cipher(Cipher.DECRYPT_MODE, bytes.copyOfRange(16, 28)).doFinal(bytes, 28, bytes.size - 28)
            Json.readObj<LoginSettings>(decrypted)
        } catch (_: AEADBadTagException) {
            null
        }
        fingerprint = hash
        current = settings
        return settings
    }

    fun write(password: String, settings: LoginSettings, reset: Boolean = false) {
        if (!MessageDigest.isEqual(digest(password), fingerprint) || consolePassword() != password) throw SecurityException()
        if (reset || !Files.exists(file)) derive(password, randomBytes(16))
        val nonce = randomBytes(12)
        val encrypted = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(Json.toJsonString(settings).toByteArray())
        Files.createDirectories(file.parent)
        val permissions = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
        val temp = Files.createTempFile(file.parent, ".console-", ".tmp", permissions)
        try {
            Files.write(temp, salt + nonce + encrypted)
            Files.move(temp, file, ATOMIC_MOVE, REPLACE_EXISTING)
            current = settings
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun derive(password: String, value: ByteArray) {
        salt = value
        val spec = PBEKeySpec(password.toCharArray(), salt, 600000, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            key = SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun cipher(mode: Int, nonce: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(128, nonce))
    }
}
