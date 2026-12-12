package com.blr19c.falowp.bot.plugins.bili.api.dynamic

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId

/**
 * 空间动态请求,offset使用上一页返回值
 */
data class DynamicPageRequest(val uid: String, val offset: String = "") {
    init {
        requireId(uid)
    }
}

/**
 * 当前账号的动态首页,可指定UP与更新基线
 */
data class DynamicFeedRequest(val offset: String = "", val uid: String? = null, val updateBaseline: String? = null) {
    init {
        uid?.let(::requireId)
    }
}
