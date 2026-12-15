package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tools.jackson.databind.JsonNode
import kotlin.time.Duration.Companion.milliseconds

/**
 * 调用原生联系人服务，转换 QQ 号、UID 与群成员资料
 */
internal class NativeContacts(private val bridge: NativeBridge) {
    private val groups = linkedSetOf<String>()
    private val groupLock = Mutex()
    private val friendLock = Mutex()
    private var categories = emptyList<JsonNode>()
    private var expires = 0L
    private val ready = CompletableDeferred<Unit>()
    private val identities = linkedMapOf<String, String>()
    private val uins = linkedMapOf<String, String>()

    private val profiles = NativeProfiles(bridge)

    @Synchronized
    fun remember(uin: String, uid: String) {
        if (uin.isEmpty() || uin == "0" || uid.isEmpty()) return
        identities.put(uin, uid)?.takeIf { it != uid }?.let { uins.remove(it) }
        uins.put(uid, uin)?.takeIf { it != uin }?.let { identities.remove(it) }
        if (identities.size > 8192) {
            val first = identities.keys.first()
            uins.remove(identities.remove(first))
        }
    }

    suspend fun uin(id: String): String {
        if (!id.startsWith("u_")) return id
        synchronized(this) { uins[id] }?.let { return it }
        val result = runCatching {
            bridge.invoke("group", "getUinByUids", listOf(id))
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        val uin = result?.path("uins")?.mapEntries()?.firstOrNull { it.first == id }?.second?.asString().orEmpty()
        remember(uin, id)
        return uin.ifEmpty { id }
    }

    suspend fun uid(id: String): String {
        if (id.startsWith("u_")) return id
        synchronized(this) { identities[id] }?.let { return it }
        val result = bridge.invoke("group", "getUidByUins", listOf(id))
        val uid = result.path("uids").mapEntries().firstOrNull { it.first == id }?.second?.asString().orEmpty()
        check(uid.isNotEmpty()) { "无法解析 QQ 用户 $id" }
        remember(id, uid)
        return uid
    }

    @Synchronized
    fun groupUpdate(type: Int, rows: List<JsonNode>) {
        if (type == 0 || type == 1) groups.clear()
        for (row in rows) {
            if (type == 3) groups.remove(row.s("groupCode")) else groups.add(row.s("groupCode"))
        }
        if (type == 0 || type == 1) ready.complete(Unit)
    }

    suspend fun groups(): List<String> {
        groupLock.withLock {
            if (!ready.isCompleted) {
                bridge.invoke("group", "getGroupList", false)
                withTimeout(12_000.milliseconds) { ready.await() }
            }
        }
        return synchronized(this) { groups.toList() }
    }

    suspend fun has(id: String): Boolean {
        return id in groups() || isFriend(id)
    }

    suspend fun isFriend(id: String, fresh: Boolean = true): Boolean {
        val uid =
            runCatching { uid(id) }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: return false
        return friends(fresh).any { row -> row.list("buddyUids").any { it.asString() == uid } }
    }

    /**
     * 复用刚读取的好友分组，显式刷新仍直接查询原生服务
     */
    suspend fun friends(fresh: Boolean): List<JsonNode> = friendLock.withLock {
        if (!fresh && System.currentTimeMillis() < expires) return@withLock categories
        val result = bridge.invoke("buddy", "getBuddyListV2", "0", fresh, 0)
        check(result.path("data").isArray) { "NTQQ 好友列表读取失败" }
        categories = result.list("data")
        expires = System.currentTimeMillis() + 15_000
        categories
    }

    /**
     * 列表已携带的 QQ 号和昵称可直接用于后续消息和通知
     */
    fun friend(uid: String, core: JsonNode) {
        remember(core.s("uin"), uid)
        profiles.friend(uid, core.s("remark").ifBlank { core.s("nick") })
    }

    fun received(row: JsonNode) {
        remember(row.s("senderUin"), row.s("senderUid"))
        if (row.i("chatType") == 1) remember(row.s("peerUin"), row.s("peerUid"))
        profiles.received(row)
    }

    fun memberUpdate(group: String, rows: JsonNode) {
        for ([uid, member] in rows.mapEntries()) {
            remember(member.s("uin"), uid)
            profiles.update(group, uid, member)
        }
    }

    /**
     * 保留事件已知的昵称，资料补全失败时不阻止消息分发
     */
    suspend fun profile(id: String, group: String?, hint: String): JsonNode {
        var name = hint
        var role = 0
        if (id.isNotBlank() && id != "0" && (group != null || name.isBlank())) {
            try {
                val uid = uid(id)
                if (group != null) role = profiles.role(group, uid)
                name = profiles.nickname(uid, group, hint)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
        return j(obj("id" to id, "nickname" to name.ifBlank { id }, "role" to role))
    }

    suspend fun role(group: String, uid: String): Int = try {
        profiles.role(group, uid)
    } catch (_: AccountRestricted) {
        //无法确认管理员权限时按普通成员处理
        0
    }
}
