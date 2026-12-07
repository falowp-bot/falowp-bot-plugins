package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.system.api.BotTarget
import com.blr19c.falowp.bot.system.capability.*

internal data class AiAccessCaller(
    val context: CapabilityContext,
    val observeSystem: Boolean = false,
    val observeMessages: Boolean = false,
    val fullAccess: Boolean = false,
    val allowedTargets: List<BotTarget> = emptyList(),
    val observeTargets: List<BotTarget> = emptyList(),
    val messageMode: String = "mention",
    val legacyTarget: Boolean = false,
) {
    fun visible(execution: CapabilityExecution): Boolean = execution.callerId == context.callerId &&
            context.capabilities?.contains(execution.capabilityId) != false

    fun execution(id: String): CapabilityExecution? =
        CapabilityManagement.execution(id, context)?.takeIf { visible(it) }
}

