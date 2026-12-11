package com.blr19c.falowp.bot.plugins.user.model

/**
 * 由适配器和平台用户标识共同确定的用户身份
 *
 * @param adapterId 接收消息中的适配器标识
 * @param platformUserId 平台用户标识
 */
data class UserIdentity(val adapterId: String, val platformUserId: String) {
    init {
        require(adapterId.isNotBlank() && adapterId.length <= 128) { "适配器标识不能为空或超过128个字符" }
        require(platformUserId.isNotBlank() && platformUserId.length <= 128) { "平台用户标识不能为空或超过128个字符" }
    }
}
