package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.api.SourceTypeEnum
import com.blr19c.falowp.bot.system.capability.core.CapabilityContext
import com.blr19c.falowp.bot.system.capability.core.CapabilityExecution
import com.blr19c.falowp.bot.system.capability.core.CapabilityIdentity
import com.blr19c.falowp.bot.system.capability.core.CapabilityManagement

/**
 * 接入凭据的权限上限,用户身份仅由系统收到的消息建立
 */
internal data class AiAccessCaller(
    val id: String,
    val type: CapabilityIdentity.Type,
    val auth: ApiAuth,
    val capabilities: Set<String>?,
    val allowedTargets: Set<BotTarget>?,
    val defaultTarget: BotTarget?,
    val observeSystem: Boolean,
    val observeMessages: Boolean,
    val observeTargets: Set<AiMessageTarget>,
    val messageMode: String,
    val invocationId: String? = null,
) {
    val callerId: String get() = "ai:external:$id"

    /**
     * 消息接收、凭据签发和后续调用共用同一份订阅范围
     */
    fun observesTarget(target: BotTarget, type: SourceTypeEnum): Boolean {
        if (!observeMessages || allowedTargets?.contains(target) == false) return false
        return observeTargets.any { it.matches(target, type) }
    }

    /**
     * 服务使用配置身份,用户须绑定有效的消息调用凭据
     */
    val context: CapabilityContext
        get() = when (type) {
            CapabilityIdentity.Type.USER -> AiInvocations.context(this, requireNotNull(invocationId) {
                "用户调用必须提供X-AI-Invocation请求头"
            })

            CapabilityIdentity.Type.SERVICE -> CapabilityContext(
                callerId, auth, capabilities, target = defaultTarget,
                identity = CapabilityIdentity(id, type, "ai"), allowedTargets = allowedTargets
            )
        }

    /**
     * HTTP和事件流统一经过system的身份、范围和扩展授权检查
     */
    fun visible(execution: CapabilityExecution): Boolean {
        val selected = if (type == CapabilityIdentity.Type.USER && invocationId == null) {
            AiInvocations.find(this, execution.callerId) ?: return false
        } else context
        return execution.callerId == selected.callerId && execution.identity == selected.identity &&
                CapabilityManagement.visible(execution, selected)
    }

    /**
     * 查询当前调用归属下可见的执行记录
     */
    fun execution(id: String): CapabilityExecution? =
        CapabilityManagement.execution(id, context)?.takeIf { visible(it) }
}
