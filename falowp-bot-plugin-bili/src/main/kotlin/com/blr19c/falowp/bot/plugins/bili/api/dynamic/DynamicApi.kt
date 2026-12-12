@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import tools.jackson.databind.JsonNode

/**
 * 动态空间、首页和详情,不自动遍历历史或产生订阅行为
 */
class DynamicApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 查询UP空间动态
     */
    suspend fun page(options: DynamicPageRequest): DynamicPage = parsePage(
        request.read(
            "/x/polymer/web-dynamic/v1/feed/space",
            parameters("host_mid" to options.uid, "offset" to options.offset) + features,
            signed = true, device = true
        )
    )

    /**
     * 查询当前登录账号的动态首页
     */
    suspend fun feed(options: DynamicFeedRequest = DynamicFeedRequest()): DynamicPage = parsePage(
        request.read(
            "/x/polymer/web-dynamic/v1/feed/all", parameters(
                "host_mid" to options.uid, "offset" to options.offset,
                "update_baseline" to options.updateBaseline
            ) + features, signed = true, authenticated = true
        )
    )

    /**
     * 检查更新基线之后的新动态数量
     */
    suspend fun updates(baseline: String): Int {
        require(baseline.matches(Regex("[0-9]+")))
        return request.read(
            "/x/polymer/web-dynamic/v1/feed/all/update", parameters("update_baseline" to baseline),
            authenticated = true
        ).requiredInt("update_num")
    }

    /**
     * 查询单条动态,转发的原动态保留在original中
     */
    suspend fun detail(id: String): BiliDynamic {
        requireId(id)
        return DynamicParser.parse(
            request.read(
                "/x/polymer/web-dynamic/v1/detail", parameters("id" to id) + features,
                signed = true
            ).path("item")
        )
    }

    /**
     * 查询转发列表
     *
     * @param offset 上一页的游标
     */
    suspend fun reposts(id: String, offset: String? = null): DynamicRepostPage {
        requireId(id)
        val data = request.read(
            "/dynamic_repost/v1/dynamic_repost/repost_detail",
            parameters("dynamic_id" to id, "offset" to offset),
            service = BiliService.DYNAMIC
        )
        return DynamicParser.reposts(data)
    }

    /**
     * 点赞或取消点赞,不使用语义不确定的切换状态
     */
    suspend fun like(id: String, liked: Boolean = true) {
        requireId(id)
        request.writeJson("/x/dynamic/feed/dyn/thumb", mapOf("dyn_id_str" to id, "up" to if (liked) 1 else 2))
    }

    private fun parsePage(data: JsonNode): DynamicPage {
        val items = data.path("items")
        val hasMore = data.path("has_more")
        if ((!items.isArray && !items.isNull) || !hasMore.isBoolean) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        val offset = data.path("offset").asString("")
        if (hasMore.asBoolean() && offset.isBlank()) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
        return DynamicPage(
            items.toList().map { DynamicParser.parse(it) }, offset, hasMore.asBoolean(),
            data.path("update_baseline").asString("").ifBlank { null })
    }

    private val features = mapOf("platform" to "web", "features" to "itemOpusStyle,opusBigCover")
}
