package com.blr19c.falowp.bot.plugins.ai.access

import com.blr19c.falowp.bot.plugins.ai.capability.AiCapabilities
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.capability.core.*
import tools.jackson.databind.JsonNode
import java.util.concurrent.ConcurrentHashMap

/**
 * 外部提交的异步任务,仅保留取消所需身份和目标,不持有原始消息
 */
internal object AiExecutions {
    private val pending = ConcurrentHashMap<String, CapabilityContext>()

    fun submit(
        id: String,
        context: CapabilityContext,
        input: JsonNode,
        options: CapabilityOptions
    ): CapabilityExecution {
        val target = context.target ?: context.botApi?.receiveMessage?.let(AdapterApplication::targetOf)
        val owner = context.copy(botApi = null, target = target, message = null)
        val execution = AiCapabilities.submit(id, context, input, options)
        pending[execution.id] = owner
        return execution
    }

    fun cleanUp() {
        pending.entries.removeIf { [id, context] ->
            CapabilityManagement.execution(id, context)?.state != CapabilityExecutionState.RUNNING
        }
    }

    fun cancelAll() {
        pending.forEach { [id, context] -> CapabilityManagement.cancel(id, context) }
        pending.clear()
    }
}
