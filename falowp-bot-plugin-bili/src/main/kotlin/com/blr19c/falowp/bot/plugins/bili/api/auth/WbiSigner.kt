package com.blr19c.falowp.bot.plugins.bili.api.auth

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.util.HexFormat

/**
 * WBI签名,密钥按客户端缓存且不混入设备指纹
 */
internal class WbiSigner(private val http: BiliHttp) {
    private val mutex = Mutex()
    private var key = ""
    private var expiresAt = 0L

    suspend fun sign(params: Map<String, String>): Map<String, String> {
        val current = mutex.withLock {
            if (System.currentTimeMillis() >= expiresAt) {
                val data =
                    http.json(http.config.apiBase, "/x/web-interface/nav", allowCodes = setOf(-101)).path("wbi_img")
                val original = listOf("img_url", "sub_url").joinToString("") {
                    data.requiredText(it).substringAfterLast('/').substringBefore('.')
                }
                if (original.length != 64) throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
                key = order.take(32).map { original[it] }.joinToString("")
                expiresAt = System.currentTimeMillis() + 3_600_000
            }
            key
        }
        return sign(params, current, System.currentTimeMillis() / 1000)
    }

    suspend fun invalidate() {
        mutex.withLock { expiresAt = 0 }
    }

    companion object {
        private val order = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
        )

        /**
         * 过滤特殊字符并按RFC3986编码签名参数
         */
        internal fun sign(params: Map<String, String>, key: String, timestamp: Long): Map<String, String> {
            val sorted =
                (params - "w_rid" - "wts").mapValues { [_, value] -> value.filterNot { it in "!'()*" } }.toSortedMap()
            sorted["wts"] = timestamp.toString()
            val query = sorted.entries.joinToString("&") { [k, v] -> "${encode(k)}=${encode(v)}" }
            sorted["w_rid"] =
                HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest((query + key).toByteArray()))
            return sorted
        }

        private fun encode(value: String): String = value.toByteArray().joinToString("") {
            val n = it.toInt() and 255
            if (n in 65..90 || n in 97..122 || n in 48..57 || n.toChar() in "-_.~") n.toChar().toString()
            else "%%%02X".format(n)
        }
    }
}
