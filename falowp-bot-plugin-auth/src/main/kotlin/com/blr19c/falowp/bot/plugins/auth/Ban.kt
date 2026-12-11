package com.blr19c.falowp.bot.plugins.auth

import com.blr19c.falowp.bot.plugins.auth.database.BanInfo
import com.blr19c.falowp.bot.plugins.auth.database.BanInfo.sourceId
import com.blr19c.falowp.bot.plugins.auth.database.BanInfo.userId
import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.listener.hooks.EventPluginExecutionHook
import com.blr19c.falowp.bot.system.listener.hooks.ReceiveMessageHook
import com.blr19c.falowp.bot.system.plugin.Plugin
import com.blr19c.falowp.bot.system.plugin.hook.beforeHook
import com.blr19c.falowp.bot.system.plugin.message.message
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll

/**
 * 禁用用户
 */
@Plugin(name = "禁用用户", tag = "权限", desc = "ban @禁用的人 unban@解禁的人")
class Ban {

    private val mutex = Mutex()
    private val banSet = mutableSetOf<Pair<String, String>>()
    private var loaded = false

    /**
     * 持有互斥锁时加载禁用名单，避免首条消息同步查库
     */
    private suspend fun ensureLoaded() {
        if (loaded) return
        val saved = suspendMultiTransaction {
            BanInfo.selectAll().map { it[userId] to it[sourceId] }.toSet()
        }
        banSet.clear()
        banSet.addAll(saved)
        loaded = true
    }

    /**
     * 查询已加载的禁用名单
     */
    private suspend fun isBanned(user: String, source: String): Boolean = mutex.withLock {
        ensureLoaded()
        banSet.contains(user to source)
    }

    private val ban = message(Regex("ban"), auth = ApiAuth.ADMINISTRATOR) {
        val banList = mutex.withLock {
            // 写入前失效缓存，提交失败或协程取消后也会重新读取
            loaded = false
            suspendMultiTransaction {
                val banList = mutableListOf<String>()
                for ([id1, nickname, auth] in this@message.receiveMessage.content.at) {
                    if (auth == ApiAuth.ADMINISTRATOR) continue
                    BanInfo.insertIgnore {
                        it[userId] = id1
                        it[sourceId] = receiveMessage.source.id
                    }
                    banList.addLast(nickname)
                }
                banList
            }
        }
        if (banList.isNotEmpty()) {
            this.sendReply("已禁用用户:${banList.joinToString(",")}", reference = true)
        }
    }

    private val unban = message(Regex("unban"), auth = ApiAuth.ADMINISTRATOR) {
        val unbanList = mutex.withLock {
            // 写入前失效缓存，提交失败或协程取消后也会重新读取
            loaded = false
            suspendMultiTransaction {
                val unbanList = mutableListOf<String>()
                for ([id1, nickname] in this@message.receiveMessage.content.at) {
                    BanInfo.deleteWhere {
                        (userId eq id1).and(sourceId eq receiveMessage.source.id)
                    }
                    unbanList.addLast(nickname)
                }
                unbanList
            }
        }
        if (unbanList.isNotEmpty()) {
            this.sendReply("已解禁用户:${unbanList.joinToString(",")}", reference = true)
        }
    }

    private val banMessageHook = beforeHook<ReceiveMessageHook>(order = Int.MIN_VALUE) { (receiveMessage) ->
        if (isBanned(receiveMessage.sender.id, receiveMessage.source.id)) this.terminate()
    }

    private val banEventHook = beforeHook<EventPluginExecutionHook>(order = Int.MIN_VALUE) { (event) ->
        if (isBanned(event.actor.id, event.source.id)) this.terminate()
    }

    init {
        ban.register()
        unban.register()
        banMessageHook.register()
        banEventHook.register()
    }
}
