package com.blr19c.falowp.bot.adapter.qqnative.adapter.capability

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import tools.jackson.databind.JsonNode
import java.net.URI

/**
 * 将群权限限定在当前群，账号权限由 system 校验
 */
internal object NativeCapabilityPermissions {
    private val privateTargets = setOf("sendPrivateMsg", "forwardFriendSingleMsg", "setInputStatus", "sendLike")

    fun description(metadata: Capability): String = when (metadata.auth) {
        ApiAuth.ORDINARY_MEMBER -> "普通成员可用，仅限当前会话及当前发起人。使用本地文件需要超级管理员权限"
        ApiAuth.MANAGER -> "需要群管理员权限，仅限当前群。使用本地文件需要超级管理员权限"
        ApiAuth.ADMINISTRATOR -> "需要超级管理员权限，可操作登录账号"
    }

    fun check(
        auth: ApiAuth,
        api: QQNativeBotApi,
        input: JsonNode,
        metadata: Capability,
        policy: NativeCapabilityPolicy
    ) {
        require(auth.code >= metadata.auth.code) { "当前用户无权调用该能力" }
        if (auth == ApiAuth.ADMINISTRATOR) return
        val message = api.receiveMessage
        require(message.source.id.isNotBlank()) { "该能力需要明确的会话上下文" }
        if (policy.scope == NativeCapabilityScope.GROUP) {
            require(message.group()) { "该能力只能在当前群聊中调用" }
        }
        checkReferences(input, message)
        if (metadata.id.removePrefix("qqnative.") in privateTargets || metadata.id == "qqnative.sendPoke" && !input.hasNonNull(
                "groupId"
            )
        ) {
            val userId = input.path("userId").asString(message.sender.id)
            require(userId.isNotBlank() && userId == message.sender.id) { "只能与当前发起人进行私聊交互" }
        }
        if (input.has("file")) checkRemoteFile(input.path("file"))
        checkMessages(input.path("chains"), message)
    }

    private fun checkReferences(value: JsonNode, message: ReceiveMessage) {
        if (value.isArray) {
            for (item in value) checkReferences(item, message)
        } else if (value.isObject) {
            if (value.hasNonNull("groupId")) {
                require(message.group() && value.path("groupId").asString() == message.source.id) { "只能操作当前群聊" }
            }
            if (value.has("target") && value.has("group")) {
                require(
                    value.path("target").asString() == message.source.id && value.path("group")
                        .asBoolean() == message.group()
                ) {
                    "只能读取当前会话的消息"
                }
            }
            value.properties().filter { it.key != "chains" }.forEach { checkReferences(it.value, message) }
        }
    }

    private fun checkMessages(chains: JsonNode, message: ReceiveMessage) {
        for (chain in chains) for (part in chain.path("messages")) {
            when (part.path("type").asString()) {
                "file", "image", "voice", "video" -> checkRemoteFile(part.path("url"))
                "music" -> require(!part.has("signUrl")) { "自定义音乐签名服务需要超级管理员权限" }
                "original" -> checkOriginal(part, message)
            }
        }
    }

    private fun checkOriginal(part: JsonNode, message: ReceiveMessage) {
        val field = if (message.source.type == SourceTypeEnum.GROUP) "groupId" else "userId"
        val other = if (field == "groupId") "userId" else "groupId"
        require(part.path(field).asString("") == message.source.id && !part.has(other)) {
            "转发原文时请用 $field 指定当前会话"
        }
    }

    private fun checkRemoteFile(value: JsonNode) {
        val uri = URI.create(value.asString())
        require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) {
            "读取机器人本地文件需要超级管理员权限，请使用 HTTP 或 HTTPS 地址"
        }
    }
}
