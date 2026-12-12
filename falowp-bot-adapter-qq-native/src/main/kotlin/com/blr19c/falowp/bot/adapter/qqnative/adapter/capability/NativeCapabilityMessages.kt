package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.*
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import tools.jackson.databind.JsonNode
import java.net.URI

/**
 * 将能力调用的消息段转换为标准消息链及 QQ 扩展消息
 */
internal object NativeCapabilityMessages {
    private val descriptions = mapOf(
        "text" to "文本：content", "at" to "提及：id", "image" to "图片：url",
        "voice" to "语音：url", "video" to "视频：url", "emoji" to "表情：id，emojiType，display",
        "file" to "离线文件：url，name", "card" to "Ark 卡片：json",
        "marketFace" to "商城表情：id，packageId，key，name",
        "dice" to "骰子：可选 result 1 到 6", "rps" to "猜拳：可选 result 1 到 3",
        "shareUser" to "用户分享：id", "shareGroup" to "群分享：id",
        "music" to "音乐卡片：provider，id，可选 signUrl",
        "original" to "消息原文：messageId，可选 groupId 或 userId",
        "qqMusic" to "QQ 音乐小程序：id，title，desc，picUrl",
        "biliVideo" to "哔哩哔哩小程序：id，title，desc，picUrl",
        "miniApp" to "预设小程序：provider，title，desc，picUrl，jumpUrl"
    )

    fun schema(): Map<String, Any> {
        val fields = listOf(
            "content", "id", "url", "name", "emojiType", "display", "key", "provider", "signUrl",
            "messageId", "groupId", "userId", "title", "desc", "picUrl", "jumpUrl"
        )
            .associateWith { mapOf<String, Any>("type" to "string") }.toMutableMap()
        fields["type"] = mapOf(
            "type" to "string", "enum" to descriptions.keys.toList(),
            "description" to descriptions.entries.joinToString("；") { [key, value] -> "$key：$value" })
        fields["packageId"] = mapOf("type" to "integer")
        fields["result"] = mapOf("type" to "integer")
        fields["json"] = mapOf("type" to "object")
        val segment = mapOf(
            "type" to "object",
            "properties" to fields,
            "required" to listOf("type"),
            "additionalProperties" to false
        )
        val chain = mapOf(
            "type" to "object", "properties" to mapOf("messages" to mapOf("type" to "array", "items" to segment)),
            "required" to listOf("messages"), "additionalProperties" to false
        )
        return mapOf("type" to "array", "items" to chain)
    }

    /**
     * 消息能力沿用 system 包装后的 BotApi，保留发送 hook 和插件归属
     */
    suspend fun send(id: String, input: JsonNode, api: QQNativeBotApi, bot: BotApi): Boolean {
        when (id) {
            "sendGroupMsg" -> bot.sendGroup(
                *decode(input.path("chains"), api),
                sourceId = input.optionalText("groupId") ?: api.receiveMessage.source.id
            )

            "sendPrivateMsg" -> bot.sendPrivate(
                *decode(input.path("chains"), api),
                sourceId = input.optionalText("userId") ?: api.receiveMessage.sender.id
            )

            "sendPoke" -> {
                val userId = input.optionalText("userId") ?: api.receiveMessage.sender.id
                val message = SendMessage.builder().nudge(userId).build()
                val groupId = input.optionalText("groupId")
                if (groupId == null) bot.sendPrivate(message, sourceId = userId)
                else bot.sendGroup(message, sourceId = groupId)
            }

            else -> return false
        }
        return true
    }

    suspend fun decode(value: JsonNode, api: QQNativeBotApi): Array<SendMessageChain> {
        require(!value.isEmpty) { "消息链不能为空" }
        return value.toList().map { chain ->
            val messages = chain.path("messages")
            require(!messages.isEmpty) { "消息段不能为空" }
            val builder = SendMessage.builder()
            val scope = QQNativeSendMessageScope(builder, api)
            for (message in messages) append(builder, scope, message)
            builder.build()
        }.toTypedArray()
    }

    private suspend fun append(builder: SendMessage.Builder, scope: QQNativeSendMessageScope, part: JsonNode) {
        when (part.text("type")) {
            "text" -> builder.text(part.text("content"))
            "at" -> builder.at(part.text("id"))
            "image" -> builder.image(part.text("url"))
            "voice" -> builder.voice(URI.create(part.text("url")))
            "video" -> builder.video(URI.create(part.text("url")))
            "emoji" -> builder.emoji(
                part.text("id"),
                part.optionalText("emojiType") ?: "1",
                part.optionalText("display") ?: ""
            )

            "file" -> builder.fileMessage(URI.create(part.text("url")), part.text("name"))
            "card" -> {
                require(part.path("json").isObject) { "缺少卡片 json" }
                builder.customCardMessage(part.path("json"))
            }

            "marketFace" -> {
                require(part.has("packageId")) { "缺少 packageId" }
                builder.marketFaceMessage(
                    part.text("id"),
                    part.path("packageId").asLong(),
                    part.text("key"),
                    part.optionalText("name") ?: "[商城表情]"
                )
            }

            "dice" -> builder.diceMessage(part.result(6))
            "rps" -> builder.rpsMessage(part.result(3))
            else -> appendShare(scope, part)
        }
    }

    private suspend fun appendShare(scope: QQNativeSendMessageScope, part: JsonNode) {
        when (part.text("type")) {
            "shareUser" -> scope.shareUserMessage(part.text("id"))
            "shareGroup" -> scope.shareGroupMessage(part.text("id"))
            "music" -> if (part.has("signUrl")) scope.musicMessage(
                part.text("provider"),
                part.text("id"),
                part.text("signUrl")
            )
            else scope.musicMessage(part.text("provider"), part.text("id"))

            "original" -> scope.appendMessage(
                part.text("messageId"),
                part.optionalText("groupId"),
                part.optionalText("userId")
            )

            "qqMusic" -> scope.qqMusicCardMessage(
                part.text("id"),
                part.text("title"),
                part.text("desc"),
                part.text("picUrl")
            )

            "biliVideo" -> scope.biliVideoCardMessage(
                part.text("id"),
                part.text("title"),
                part.text("desc"),
                part.text("picUrl")
            )

            "miniApp" -> scope.cardMessage(
                part.text("provider"),
                part.text("title"),
                part.text("desc"),
                part.text("picUrl"),
                part.text("jumpUrl")
            )

            else -> error("不支持的消息类型:${part.path("type")}")
        }
    }

    private fun JsonNode.text(name: String): String {
        require(path(name).isString) { "缺少字符串参数:$name" }
        return path(name).asString()
    }

    private fun JsonNode.optionalText(name: String): String? = if (hasNonNull(name)) text(name) else null

    private fun JsonNode.result(max: Int): Int? = if (!has("result")) null else path("result").asInt().also {
        require(it in 1..max) { "result 必须在 1 到 $max 之间" }
    }
}
