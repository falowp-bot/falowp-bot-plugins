@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.system.json.Json

/**
 * 视频弹幕,列表只包含当前可见弹幕池
 */
class DanmakuApi internal constructor(private val request: BiliRequestExecutor) {
    suspend fun list(cid: String): List<VideoDanmaku> {
        requireId(cid)
        val xml = request.http.request(request.http.config.apiBase, "/x/v1/dm/list.so", parameters("oid" to cid))
        return buildList {
            readDanmaku(xml) { raw, text ->
                val parts = raw.split(',')
                if (parts.size < 8) return@readDanmaku
                val seconds = parts[0].toDoubleOrNull() ?: return@readDanmaku
                if (!seconds.isFinite() || seconds < 0) return@readDanmaku
                add(
                    VideoDanmaku(
                        parts[7], text, seconds, parts[1].toIntOrNull() ?: return@readDanmaku,
                        parts[2].toIntOrNull() ?: return@readDanmaku, parts[3].toIntOrNull() ?: return@readDanmaku
                    )
                )
            }
        }
    }

    suspend fun send(
        video: VideoId, cid: String, text: String, millis: Long, mode: Int = 1, size: Int = 25, color: Int = 0xffffff
    ): String {
        requireId(cid)
        require(text.isNotBlank() && millis >= 0 && mode in setOf(1, 4, 5) && size > 0 && color in 0..0xffffff)
        val data = request.execute(
            BiliEndpoint(
                "/x/v2/dm/post", method = BiliMethod.POST, authentication = BiliAuthentication.CSRF,
                signed = true, device = true, decode = { it }
            ), parameters("web_location" to 1315873), video.parameters() + parameters(
                "type" to 1, "oid" to cid, "msg" to text, "progress" to millis, "color" to color,
                "fontsize" to size, "pool" to 0, "mode" to mode, "rnd" to System.currentTimeMillis() * 1000
            )
        )
        return data.requiredText(if (data.hasNonNull("dmid_str")) "dmid_str" else "dmid")
    }

    suspend fun recall(cid: String, id: String) {
        requireId(cid)
        requireId(id)
        request.write("/x/dm/recall", parameters("cid" to cid, "dmid" to id))
    }

    /**
     * 发布或修改作者弹幕,传入关联视频时显示视频卡片
     */
    suspend fun interaction(
        aid: String, cid: String, millis: Long, message: String, related: VideoId.Bv? = null, id: String? = null
    ): String {
        requireId(aid)
        requireId(cid)
        id?.let(::requireId)
        require(message.isNotBlank() && millis >= 0)
        val content = parameters("msg" to message, "bvid" to related?.value)
        val data = request.write(
            "/x/v2/dm/command/post", parameters(
                "aid" to aid, "cid" to cid, "progress" to millis, "plat" to if (id == null) 1 else 8,
                "type" to if (related == null) 1 else 2, "data" to Json.toJsonString(content), "dmid" to id
            )
        )
        return data.requiredText(if (data.hasNonNull("idStr")) "idStr" else "id")
    }
}

data class VideoDanmaku(val id: String, val text: String, val seconds: Double, val mode: Int, val size: Int, val color: Int)
