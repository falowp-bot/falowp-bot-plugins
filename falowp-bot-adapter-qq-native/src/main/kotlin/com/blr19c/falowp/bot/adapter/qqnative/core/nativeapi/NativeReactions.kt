package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.Wire.m
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.Wire.n
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.Wire.s
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.Wire.u

/**
 * 添加和取消消息表情回应
 */
internal class NativeReactions(private val bridge: NativeBridge) {
    suspend fun set(peer: Peer, sequence: String, emoji: String, type: String, enabled: Boolean) {
        val seq = sequence.toLongOrNull()
        require(seq != null && seq in 1..0xffffffffL) { "消息尚无有效序列号，不能贴表情" }
        require(emoji.toLongOrNull()?.let { it >= 0 } == true && type in setOf("1", "2")) { "表情标识或类型无效" }
        if (peer.chatType != 2) {
            checkResult(bridge.msg("setMsgEmojiLikes", peer, sequence, emoji, type, enabled), "setMsgEmojiLikes")
            return
        }
        val group = peer.peerUid.toLongOrNull()
        require(group != null && group in 1..0xffffffffL) { "群号无效" }
        // 固定版本 NTQQ 的群回应接口会返回鉴权或网络错误，使用同一登录会话发送群回应协议。
        val sub = if (enabled) 1 else 2
        val body = cat(n(2, group), n(3, seq), m(4, emoji), n(5, type.toInt()), n(6, 0), n(7, 0))
        val result = bridge.packet("OidbSvcTrpcTcp.0x9082_$sub", cat(n(1, 0x9082), n(2, sub), m(4, body), n(12, 1)))
        check(u(result, 1) == 0x9082uL && u(result, 2) == sub.toULong()) { "群表情回应回执不匹配" }
        check(u(result, 3) == 0uL) { "群表情回应失败 (${u(result, 3)})：${s(result, 5)}" }
    }
}
