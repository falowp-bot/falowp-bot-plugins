package com.blr19c.falowp.bot.adapter.tg.database

import com.blr19c.falowp.bot.adapter.tg.api.TelegramChat
import com.blr19c.falowp.bot.adapter.tg.api.TelegramUser
import com.blr19c.falowp.bot.plugins.db.suspendMultiTransaction
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*

/**
 * 连续一周没有新更新时，Telegram 可能重新随机分配编号
 */
internal class TelegramCursor(val next: Long, val time: Long = System.currentTimeMillis()) {
    fun offset(): Long? = next.takeIf { System.currentTimeMillis() - time < 7 * 86_400_000L }
}

/**
 * 按机器人账号隔离会话、成员和长轮询进度。不从群成员记录推断可私聊的目标
 */
internal class TelegramStore(private val botId: Long, private val database: String?) {
    suspend fun initialize(): TelegramCursor? = suspendMultiTransaction(database) {
        SchemaUtils.create(Chats, Members, Cursors)
        Cursors.selectAll().where { Cursors.bot eq botId }.singleOrNull()
            ?.let { TelegramCursor(it[Cursors.next], it[Cursors.time]) }
    }

    suspend fun acknowledge(offset: Long): TelegramCursor = suspendMultiTransaction(database) {
        val cursor = TelegramCursor(offset)
        Cursors.upsert {
            it[bot] = botId
            it[next] = cursor.next
            it[time] = cursor.time
        }
        cursor
    }

    suspend fun remember(chat: TelegramChat, sender: TelegramUser?) = suspendMultiTransaction(database) {
        Chats.upsert {
            it[bot] = botId
            it[id] = chat.id
            it[type] = chat.type
        }
        if (sender != null) {
            Members.upsert {
                it[bot] = botId
                it[Members.chat] = chat.id
                it[id] = sender.id
                it[username] = sender.username?.lowercase()
                it[name] = sender.displayName.take(256)
            }
        }
    }

    suspend fun forget(chatId: Long) = suspendMultiTransaction(database) {
        Members.deleteWhere { (bot eq botId) and (chat eq chatId) }
        Chats.deleteWhere { (bot eq botId) and (id eq chatId) }
        Unit
    }

    suspend fun removeMember(chatId: Long, userId: Long) = suspendMultiTransaction(database) {
        Members.deleteWhere { (bot eq botId) and (chat eq chatId) and (id eq userId) }
        Unit
    }

    suspend fun type(chatId: Long): String? = suspendMultiTransaction(database) {
        Chats.select(Chats.type).where { (Chats.bot eq botId) and (Chats.id eq chatId) }
            .singleOrNull()?.get(Chats.type)
    }

    suspend fun groups(): List<Long> = suspendMultiTransaction(database) {
        Chats.select(Chats.id).where {
            (Chats.bot eq botId) and (Chats.type inList listOf("group", "supergroup"))
        }.map { it[Chats.id] }
    }

    suspend fun member(chatId: Long, username: String): Long? = suspendMultiTransaction(database) {
        Members.select(Members.id).where {
            (Members.bot eq botId) and (Members.chat eq chatId) and (Members.username eq username.lowercase())
        }.singleOrNull()?.get(Members.id)
    }

    suspend fun name(chatId: Long, userId: Long): String? = suspendMultiTransaction(database) {
        Members.select(Members.name).where {
            (Members.bot eq botId) and (Members.chat eq chatId) and (Members.id eq userId)
        }.singleOrNull()?.get(Members.name)
    }
}

private object Chats : Table("tg_bot_chat") {
    val bot = long("bot_id")
    val id = long("chat_id")
    val type = varchar("chat_type", 32)
    override val primaryKey = PrimaryKey(bot, id)
}

private object Members : Table("tg_bot_member") {
    val bot = long("bot_id")
    val chat = long("chat_id")
    val id = long("user_id")
    val username = varchar("username", 256).nullable()
    val name = varchar("display_name", 256)
    override val primaryKey = PrimaryKey(bot, chat, id)

    init {
        index(false, bot, chat, username)
    }
}

private object Cursors : Table("tg_bot_cursor") {
    val bot = long("bot_id")
    val next = long("next_offset")
    val time = long("updated_at")
    override val primaryKey = PrimaryKey(bot)
}
