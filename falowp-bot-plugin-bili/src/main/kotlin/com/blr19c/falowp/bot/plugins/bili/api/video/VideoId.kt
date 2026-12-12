package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.client.requireId

/**
 * 视频标识,AV和BV二选一,不接受语义不明的裸字符串
 */
sealed interface VideoId {
    data class Av(val value: String) : VideoId {
        init {
            requireId(value)
        }
    }

    data class Bv(val value: String) : VideoId {
        init {
            require(value.matches(Regex("BV[0-9A-Za-z]{10}"))) { "BV号格式无效" }
        }
    }
}

internal fun VideoId.parameters(): Map<String, String> = when (this) {
    is VideoId.Av -> mapOf("aid" to value)
    is VideoId.Bv -> mapOf("bvid" to value)
}
