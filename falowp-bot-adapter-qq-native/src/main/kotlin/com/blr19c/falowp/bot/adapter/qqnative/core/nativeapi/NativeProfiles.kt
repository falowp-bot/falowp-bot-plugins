package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * 按会话隔离用户昵称和群成员资料。群名片与角色只在对应群内生效
 * 角色有效期独立于昵称，局部资料更新不能延长旧权限
 */
internal class NativeProfiles(private val bridge: NativeBridge) {
    private data class Name(val value: String, val expires: Long)
    private data class Role(val value: Int, val expires: Long)

    private val names = linkedMapOf<String, Name>()
    private val roles = linkedMapOf<String, Role>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Int>>()
    private val locks = Array(32) { Mutex() }

    @Synchronized
    private fun rememberName(key: String, name: String) {
        names.remove(key)
        if (name.isBlank()) return
        names[key] = Name(name, System.currentTimeMillis() + 300_000)
        if (names.size > 4096) names.remove(names.keys.first())
    }

    @Synchronized
    private fun rememberRole(key: String, role: Int) {
        roles.remove(key)
        roles[key] = Role(role, System.currentTimeMillis() + if (role == 0) 5000 else 60_000)
        if (roles.size > 4096) roles.remove(roles.keys.first())
    }

    fun friend(uid: String, name: String) {
        if (uid.isNotBlank() && name.isNotBlank()) rememberName(uid, name)
    }

    /**
     * 只读取消息自带资料，不把历史消息中的角色当成当前权限
     */
    fun received(row: JsonNode) {
        val uid = row.s("senderUid")
        if (uid.isBlank()) return
        row.s("sendNickName").takeIf { it.isNotBlank() }?.let { rememberName(uid, it) }
        if (row.i("chatType") == 2) {
            val key = "${row.s("peerUid")}/$uid"
            row.s("sendMemberName").takeIf { it.isNotBlank() }?.let { rememberName(key, it) }
        }
    }

    /**
     * 按回调实际携带的字段增量更新，退群立即清除名片和权限
     */
    @Synchronized
    fun update(group: String, uid: String, member: JsonNode) {
        val key = "$group/$uid"
        if (member.path("isDelete").asBoolean(false)) {
            names.remove(key)
            rememberRole(key, 0)
            pending[key]?.complete(0)
            return
        }
        if (member.hasValue("cardName")) rememberName(key, member.s("cardName"))
        if (member.s("nick").isNotBlank()) rememberName(uid, member.s("nick"))
        if (member.hasValue("role")) {
            val role = member.i("role")
            rememberRole(key, role)
            pending[key]?.complete(role)
        }
    }

    @Synchronized
    private fun name(key: String): String? = names[key]?.takeIf { it.expires > System.currentTimeMillis() }?.value

    suspend fun nickname(uid: String, group: String?, hint: String): String {
        if (group != null) name("$group/$uid")?.let { return it }
        if (hint.isNotBlank()) return hint
        name(uid)?.let { return it }
        return locks[(uid.hashCode() and Int.MAX_VALUE) % locks.size].withLock {
            name(uid)?.let { return@withLock it }
            val result = bridge.invoke("profile", "getCoreAndBaseInfo", "nodeStore", listOf(uid))
            val core = result.mapEntries().firstOrNull { it.first == uid }?.second?.path("coreInfo")
            val nickname = core?.s("remark").orEmpty().ifBlank { core?.s("nick").orEmpty() }
            rememberName(uid, nickname)
            nickname
        }
    }

    /**
     * 同一成员共用一次查询。超时按普通成员处理，短暂缓存缺失结果
     */
    suspend fun role(group: String, uid: String): Int {
        if (uid.isBlank() || group.isBlank()) return 0
        val key = "$group/$uid"
        val completion = CompletableDeferred<Int>()
        val previous = synchronized(this) {
            roles[key]?.takeIf { it.expires > System.currentTimeMillis() }?.let { return it.value }
            pending.putIfAbsent(key, completion)
        }
        if (previous != null) return withTimeoutOrNull(1.seconds) { previous.await() } ?: 0
        try {
            return withTimeoutOrNull(1.seconds) {
                val reply = bridge.invoke("group", "getMemberInfo", group, listOf(uid), false)
                if (reply.i("result") == 0) completion.await() else 0
            } ?: 0
        } finally {
            synchronized(this) {
                if (completion.complete(0)) rememberRole(key, 0)
                pending.remove(key, completion)
            }
        }
    }
}
