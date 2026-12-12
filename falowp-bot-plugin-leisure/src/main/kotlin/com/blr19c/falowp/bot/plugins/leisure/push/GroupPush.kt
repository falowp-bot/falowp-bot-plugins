package com.blr19c.falowp.bot.plugins.leisure.push

import com.blr19c.falowp.bot.system.api.BotApi
import com.blr19c.falowp.bot.system.api.SendMessageChain
import kotlinx.coroutines.CancellationException
import tools.jackson.databind.JsonNode

/**
 * 按配置推送群消息,未配置或空列表表示全部群
 */
internal suspend fun BotApi.sendConfiguredGroups(message: SendMessageChain, groups: JsonNode) {
    require(groups.isMissingNode || groups.isNull || groups.isArray) { "推送群配置groups必须为数组" }
    val groupIds = groups.toList().map { group ->
        require(group.isString || group.isIntegralNumber) { "推送群号必须为字符串或整数" }
        val groupId = group.asString().trim()
        require(groupId.isNotEmpty()) { "推送群号不能为空" }
        groupId
    }.distinct()
    if (groupIds.isEmpty()) {
        sendAllGroup(message)
        return
    }
    for (groupId in groupIds) {
        try {
            sendGroup(message, sourceId = groupId)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("休闲消息推送群{}失败:{}", groupId, ex.javaClass.simpleName)
        }
    }
}
