package com.blr19c.falowp.bot.plugins.bili.api.live

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.system.json.Json
import com.blr19c.falowp.bot.system.json.safeString
import io.ktor.client.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.*
import kotlinx.coroutines.*
import tools.jackson.databind.JsonNode
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import kotlin.collections.ArrayDeque
import kotlin.time.Duration.Companion.milliseconds

/**
 * B 站直播信息流客户端
 */
internal class BiliLiveStream(
    private val client: HttpClient,
    private val roomId: Long,
    private val uid: Long,
    private val token: String,
    private val buvid: String,
    private val host: String,
    private val wssPort: Int,
) {

    private fun parseMessage(raw: JsonNode): BiliLiveStreamMessage {
        val command = raw.path("cmd").safeString()
        val type = BiliLiveMessageType.from(command)
        val data = raw.path("data")
        val messageData = when (type) {
            BiliLiveMessageType.DANMU -> raw.path("info").let { info ->
                val medal = info.path(3)
                BiliLiveMessageData.Danmu(
                    info.path(2).path(0).asLong(), info.path(2).path(1).safeString(), info.path(1).safeString(),
                    medal(medal.path(0).asInt(), medal.path(1).safeString(), medal.path(12).asLong(), 0),
                )
            }

            BiliLiveMessageType.GIFT -> BiliLiveMessageData.Gift(
                data.path("uid").asLong(), data.path("uname").safeString(), data.path("giftName").safeString(),
                data.path("num").asLong(data.path("batch_combo_num").asLong()), data.path("price").asLong(),
                data.path("total_coin").asLong(), data.path("coin_type").safeString(),
                medal(data.path("medal_info")),
            )

            BiliLiveMessageType.ENTER -> parseEnter(data)

            BiliLiveMessageType.GUARD -> BiliLiveMessageData.Guard(
                data.path("uid").asLong(),
                data.path("username").safeString().ifBlank { data.path("uname").safeString() },
                data.path("guard_level").asInt(), data.path("num").asInt(), data.path("price").asLong(),
            )

            BiliLiveMessageType.SUPER_CHAT -> BiliLiveMessageData.SuperChat(
                data.path("uid").asLong(), data.path("user_info").path("uname").safeString(),
                data.path("message").safeString(), data.path("price").asInt(), medal(data.path("medal_info")),
            )

            else -> null
        }
        return BiliLiveStreamMessage(type, command, messageData, raw)
    }

    private fun parseEnter(data: JsonNode): BiliLiveMessageData.Enter? {
        val userName = data.path("uname").safeString()
        if (userName.isNotBlank()) return BiliLiveMessageData.Enter(
            data.path("uid").asLong(), userName, data.path("msg_type").asInt(1), medal(data.path("fans_medal")),
        )

        val pb = data.path("pb").safeString()
        if (pb.isBlank()) return null
        var userId = 0L
        var protobufUserName = ""
        var msgType = 0
        var fansMedal: BiliFansMedal? = null
        val reader = ProtobufReader(Base64.getDecoder().decode(pb))
        while (true) {
            (val number, val varInt, val bytes) = reader.next() ?: break
            when (number) {
                1 -> userId = varInt ?: userId
                2 -> protobufUserName = bytes?.decodeToString() ?: protobufUserName
                5 -> msgType = varInt?.toInt() ?: msgType
                9 -> fansMedal = bytes?.let(::protobufMedal)
            }
        }
        return protobufUserName.takeIf(String::isNotBlank)
            ?.let { BiliLiveMessageData.Enter(userId, it, msgType, fansMedal) }
    }

    private fun medal(node: JsonNode): BiliFansMedal? = medal(
        node.path("medal_level").asInt(node.path("level").asInt()),
        node.path("medal_name").safeString().ifBlank { node.path("name").safeString() },
        node.path("target_id").asLong(node.path("ruid").asLong()),
        node.path("anchor_roomid").asLong(node.path("roomid").asLong()),
    )

    private fun medal(level: Int, name: String, anchorId: Long, anchorRoomId: Long): BiliFansMedal? =
        if (level == 0 && name.isBlank() && anchorId == 0L && anchorRoomId == 0L) null
        else BiliFansMedal(level, name, anchorId, anchorRoomId)

    private fun protobufMedal(bytes: ByteArray): BiliFansMedal? {
        var level = 0
        var name = ""
        var anchorId = 0L
        var anchorRoomId = 0L
        val reader = ProtobufReader(bytes)
        while (true) {
            (val number, val varInt, val bytes) = reader.next() ?: break
            when (number) {
                1 -> anchorId = varInt ?: anchorId
                2 -> level = varInt?.toInt() ?: level
                3 -> name = bytes?.decodeToString() ?: name
                12 -> anchorRoomId = varInt ?: anchorRoomId
            }
        }
        return medal(level, name, anchorId, anchorRoomId)
    }

    private data class ProtobufField(val number: Int, val varInt: Long? = null, val bytes: ByteArray? = null) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as ProtobufField

            if (number != other.number) return false
            if (varInt != other.varInt) return false
            if (!bytes.contentEquals(other.bytes)) return false

            return true
        }

        override fun hashCode(): Int {
            var result = number
            result = 31 * result + varInt.hashCode()
            result = 31 * result + (bytes?.contentHashCode() ?: 0)
            return result
        }
    }

    /** 只实现直播消息当前使用到的 protobuf wire types。 */
    private class ProtobufReader(private val bytes: ByteArray) {
        private var index = 0

        fun next(): ProtobufField? {
            if (index >= bytes.size) return null
            val tag = varint().toInt()
            val number = tag ushr 3
            return when (val wireType = tag and 7) {
                0 -> ProtobufField(number, varInt = varint())
                1 -> skip(8).let { ProtobufField(number) }
                2 -> {
                    val length = varint().toInt()
                    require(length >= 0 && index + length <= bytes.size) { "无效的直播 protobuf" }
                    ProtobufField(number, bytes = bytes.copyOfRange(index, index + length)).also { index += length }
                }

                5 -> skip(4).let { ProtobufField(number) }
                else -> throw IllegalArgumentException("不支持的 protobuf wire type: $wireType")
            }
        }

        private fun varint(): Long {
            var value = 0L
            var shift = 0
            while (index < bytes.size && shift < 64) {
                val current = bytes[index++].toInt() and 0xff
                value = value or ((current and 0x7f).toLong() shl shift)
                if (current and 0x80 == 0) return value
                shift += 7
            }
            throw IllegalArgumentException("无效的直播 protobuf")
        }

        private fun skip(length: Int) {
            require(index + length <= bytes.size) { "无效的直播 protobuf" }
            index += length
        }
    }

    var authenticated = false
        private set

    /**
     * 鉴权前允许切换服务器,鉴权后由调用方决定是否重连
     */
    suspend fun connect(timeoutMillis: Long, cookie: String?, onMessage: suspend (BiliLiveStreamMessage) -> Unit) {
        var connection: DefaultClientWebSocketSession? = null
        try {
            val first = network {
                withTimeout(timeoutMillis.milliseconds) {
                    val socket = client.webSocketSession("wss://$host:$wssPort/sub") {
                        cookie?.let { header(HttpHeaders.Cookie, it) }
                    }
                    connection = socket
                    val auth = mapOf(
                        "uid" to uid, "roomid" to roomId, "protover" to 2, "buvid" to buvid,
                        "platform" to "web", "type" to 2, "key" to token
                    )
                    socket.send(packet(7, Json.toJsonString(auth).encodeToByteArray()))
                    var messages = emptyList<BiliLiveStreamMessage>()
                    while (!authenticated) {
                        val frame = socket.incoming.receive()
                        if (frame is Frame.Binary) messages = decode(frame.readBytes())
                    }
                    messages
                }
            }
            val socket = checkNotNull(connection)
            coroutineScope {
                val heartbeat = launch {
                    while (isActive) {
                        delay(30_000.milliseconds)
                        network { socket.send(packet(2)) }
                    }
                }
                try {
                    var messages = first
                    while (true) {
                        for (message in messages) {
                            onMessage(message)
                            if (message.command == "PREPARING") return@coroutineScope
                        }
                        val frame = network {
                            val result = socket.incoming.receiveCatching()
                            result.exceptionOrNull()?.let { throw it }
                            result.getOrNull()
                        } ?: break
                        messages = if (frame is Frame.Binary) decode(frame.readBytes()) else emptyList()
                    }
                } finally {
                    heartbeat.cancel()
                }
            }
        } finally {
            connection?.cancel()
        }
    }

    private fun packet(operation: Int, body: ByteArray = byteArrayOf()): Frame.Binary {
        val bytes = ByteBuffer.allocate(16 + body.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(16 + body.size).putShort(16).putShort(1).putInt(operation).putInt(1).put(body)
        return Frame.Binary(true, bytes.array())
    }

    /**
     * 只转换连接异常,调用方的消息处理异常原样传递
     */
    private suspend fun <T> network(block: suspend () -> T): T {
        try {
            return block()
        } catch (ex: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw BiliApiException(BiliErrorKind.TIMEOUT)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: BiliApiException) {
            throw ex
        } catch (_: Exception) {
            throw BiliApiException(BiliErrorKind.NETWORK)
        }
    }

    private suspend fun decode(frame: ByteArray): List<BiliLiveStreamMessage> {
        val messages = mutableListOf<BiliLiveStreamMessage>()
        val pending = ArrayDeque<ByteBuffer>()
        pending.add(ByteBuffer.wrap(frame))
        var expandedBytes = 0L
        try {
            while (pending.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val bytes = pending.first()
                if (!bytes.hasRemaining()) {
                    pending.removeFirst()
                    continue
                }
                val start = bytes.position()
                val size = bytes.int
                val header = bytes.short.toInt() and 0xffff
                val version = bytes.short.toInt() and 0xffff
                val operation = bytes.int
                require(header in 16..size && size <= bytes.limit() - start && version in 0..2)
                bytes.position(start + header)
                val body = ByteArray(size - header)
                bytes.get(body)
                when {
                    version == 2 -> {
                        val expanded = body.inflate()
                        expandedBytes += expanded.size
                        require(expandedBytes <= 32 * 1024 * 1024 && pending.size <= 16)
                        pending.addFirst(ByteBuffer.wrap(expanded))
                    }

                    operation == 8 -> {
                        val code = Json.readJsonNode(body).requiredInt("code")
                        if (code != 0) throw BiliApiException(BiliErrorKind.AUTHENTICATION, code)
                        authenticated = true
                    }

                    operation == 5 && authenticated -> messages.add(parseMessage(Json.readJsonNode(body)))
                }
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: BiliApiException) {
            throw ex
        } catch (_: Exception) {
            throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        }
        return messages
    }

    private suspend fun ByteArray.inflate(maxSize: Int = 16 * 1024 * 1024): ByteArray {
        val inflater = Inflater()
        val context = currentCoroutineContext()

        try {
            inflater.setInput(this)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)

            while (!inflater.finished()) {
                context.ensureActive()

                val size = inflater.inflate(buffer)
                if (size > 0) {
                    require(size <= maxSize - output.size()) {
                        "解压数据超过大小限制"
                    }
                    output.write(buffer, 0, size)
                } else if (!inflater.finished()) {
                    throw DataFormatException("无效或不完整的 Zlib 数据")
                }
            }
            return output.toByteArray()
        } finally {
            inflater.end()
        }
    }
}
