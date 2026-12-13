@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.editor

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.system.json.Json

/**
 * 创作中心分段章节和高能看点,每次提交替换指定分P的同类配置
 */
class CardApi internal constructor(private val request: BiliRequestExecutor) {
    suspend fun list(aid: String, cid: String): List<CardGroup> {
        requireId(aid)
        requireId(cid)
        val result = request.read(
            "/x/web/allcards", parameters("aid" to aid, "cid" to cid), authenticated = true, service = BiliService.MEMBER
        )
        val groups = result.path("catalog")
        if (groups.isNull || groups.isMissingNode) return emptyList()
        if (!groups.isArray) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return groups.asIterable().mapNotNull { group ->
            val type = CardType.entries.find { it.value == group.requiredInt("type") } ?: return@mapNotNull null
            CardGroup(type, decodeResponse(group.path("cards")), group.path("permanent").asInt(0) == 1)
        }
    }

    suspend fun replace(aid: String, cid: String, group: CardGroup) {
        require(group.cards.isNotEmpty()) { "请使用clear清空指定类型的配置" }
        require(group.cards.zipWithNext().all { [left, right] -> left.to <= right.from }) { "时间段必须有序且不重叠" }
        save(aid, cid, group)
    }

    suspend fun clear(aid: String, cid: String, type: CardType) = save(aid, cid, CardGroup(type, emptyList()))

    private suspend fun save(aid: String, cid: String, group: CardGroup) {
        requireId(aid)
        requireId(cid)
        (val type, val cards, val permanent) = group
        val fields = parameters(
            "aid" to aid, "cid" to cid, "type" to type.value, "cards" to Json.toJsonString(cards),
            "permanent" to if (type == CardType.CHAPTER) (if (permanent) 1 else 0) else null
        )
        request.write("/x/web/card/submit", fields, BiliService.MEMBER)
    }
}

enum class CardType(val value: Int) { HIGHLIGHT(1), CHAPTER(2) }

data class CardGroup(val type: CardType, val cards: List<TimeCard>, val permanent: Boolean = false)

/**
 * 时间单位为秒
 */
data class TimeCard(val from: Long, val to: Long, val content: String) {
    init {
        require(from in 0 until to && content.isNotBlank())
    }
}
