package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.config.AiConfig
import com.blr19c.falowp.bot.plugins.ai.resource.AiResourceMessage
import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * 真实消息对应的短期调用凭据,绑定接入客户端、发送人、目标和附件
 * 凭据失效后不能发起新调用,已创建任务的后续授权由system统一检查
 */
internal object AiInvocations {
    /**
     * 短期消息授权,保留原始BotApi供插件读取附件和引用,不主动下载附件
     */
    data class Invocation(
        val id: String,
        val clientId: String,
        val context: CapabilityContext,
        val target: BotTarget,
        val resourceIds: Set<String>,
        val expiresAt: Long,
    )

    private val entries = ConcurrentHashMap<String, Invocation>()

    /**
     * 为已接纳的真实消息签发客户端专属凭据
     */
    @Synchronized
    fun create(caller: AiAccessCaller, botApi: BotApi, target: BotTarget, resources: AiResourceMessage): Invocation {
        val message = botApi.receiveMessage
        require(caller.type == CapabilityIdentity.Type.USER) { "只有用户客户端可以接收消息调用凭据" }
        if (!caller.observeMessages || target !in caller.observeTargets || caller.allowedTargets?.contains(target) == false) {
            throw SecurityException("消息目标不在客户端订阅范围内")
        }
        require(message.sender.id.isNotBlank()) { "消息缺少用户身份" }
        cleanUp()
        check(entries.size < AiConfig.maxInvocations()) { "用户调用数量已达上限" }
        val id = UUID.randomUUID().toString()
        val context = CapabilityContext(
            callerId = "${caller.callerId}:$id",
            auth = if (message.sender.auth.code < caller.auth.code) message.sender.auth else caller.auth,
            capabilities = caller.capabilities,
            botApi = botApi,
            identity = CapabilityIdentity(message.sender.id, CapabilityIdentity.Type.USER, message.adapter.id),
            allowedTargets = setOf(target)
        )
        return Invocation(
            id, caller.id, context, target, resources.attachments.map { it.id }.toSet(),
            System.currentTimeMillis() + AiConfig.invocationSeconds() * 1000
        ).also { entries[id] = it }
    }

    /**
     * 检查凭据归属和有效期,并与客户端当前配置取交集
     */
    fun context(caller: AiAccessCaller, id: String): CapabilityContext {
        val entry = entries[id]?.takeIf { (val clientId, val expiresAt) ->
            clientId == caller.id && expiresAt > System.currentTimeMillis()
        } ?: throw SecurityException("消息调用凭据不存在或已过期")
        val saved = entry.context
        if (caller.type != CapabilityIdentity.Type.USER || !caller.observeMessages ||
            entry.target !in caller.observeTargets || caller.allowedTargets?.contains(entry.target) == false
        ) throw SecurityException("消息调用权限已失效")
        val capabilities = saved.capabilities
        return saved.copy(
            auth = if (saved.auth.code < caller.auth.code) saved.auth else caller.auth,
            capabilities = when {
                capabilities == null -> caller.capabilities
                caller.capabilities == null -> capabilities
                else -> capabilities.intersect(caller.capabilities)
            }
        )
    }

    /**
     * 根据执行记录归属查找仍有效的用户上下文,供事件推送使用
     */
    fun find(caller: AiAccessCaller, callerId: String): CapabilityContext? {
        val prefix = "${caller.callerId}:"
        if (!callerId.startsWith(prefix)) return null
        return try {
            context(caller, callerId.removePrefix(prefix))
        } catch (_: SecurityException) {
            null
        }
    }

    /**
     * 附件须属于当前凭据绑定的消息
     */
    fun checkResource(caller: AiAccessCaller, resourceId: String) {
        val id = caller.invocationId ?: throw SecurityException("附件访问必须提供消息调用凭据")
        context(caller, id)
        if (entries[id]?.resourceIds?.contains(resourceId) != true) throw SecurityException("附件不属于本次消息")
    }

    fun cleanUp() = entries.entries.removeIf { it.value.expiresAt <= System.currentTimeMillis() }
    fun clear() = entries.clear()
}
