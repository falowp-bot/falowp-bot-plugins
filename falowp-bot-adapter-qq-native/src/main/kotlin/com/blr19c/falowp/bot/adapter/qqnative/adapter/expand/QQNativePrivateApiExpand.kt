@file:Suppress("unused")
@file:CapabilityCategory("账号与好友")

package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand

import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapabilityPolicy
import com.blr19c.falowp.bot.system.capability.annotation.Capability
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityCategory
import com.blr19c.falowp.bot.system.capability.annotation.CapabilityParam
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapabilityScope
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeOnlineStatus
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativePrivateApiExpand
import com.blr19c.falowp.bot.system.api.ApiAuth

/**
 * 获取 Cookies
 *
 * 获取指定域名的 Cookies
 *
 * @param domain 域名
 */
@Capability(
    id = "qqnative.getCookies", name = "获取 Cookies",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@CapabilityParam(name = "domain", desc = "域名")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getCookies(domain: String): QQNativePrivateApiExpand.Cookies {
    return expandRequest("get_cookies", mapOf("domain" to domain))
}

/**
 * 获取好友列表
 *
 * @param noCache 是否禁用缓存
 */
@Capability(
    id = "qqnative.getFriendList", name = "获取好友列表",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@CapabilityParam(name = "noCache", desc = "是否禁用缓存")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getFriendList(noCache: Boolean = true): List<QQNativePrivateApiExpand.FriendUser> {
    return expandRequest("get_friend_list", mapOf("no_cache" to noCache))
}

/**
 * 获取最近会话
 *
 * @param count 获取数量
 */
@Capability(
    id = "qqnative.getRecentContact", name = "获取最近会话", category = "消息与会话",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@CapabilityParam(name = "count", desc = "获取数量")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getRecentContact(count: Long): List<QQNativePrivateApiExpand.RecentContactItemItem> {
    return expandRequest("get_recent_contact", mapOf("count" to count))
}

/**
 * 点赞
 *
 * @param userId 用户ID
 * @param times 点赞次数
 */
@Capability(
    id = "qqnative.sendLike", name = "点赞",
    auth = ApiAuth.ORDINARY_MEMBER, readOnly = false
)
@CapabilityParam(name = "userId", desc = "用户ID")
@CapabilityParam(name = "times", desc = "点赞次数")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.CONVERSATION, defaults = ["userId=sender"])
suspend fun QQNativeBotApi.sendLike(userId: String = this.receiveMessage.sender.id, times: Long) {
    expandUnit("send_like", mapOf("user_id" to userId, "times" to times))
}

/**
 * 处理加好友请求
 *
 * @param flag 请求标识
 * @param approve 是否同意
 * @param remark 备注
 */
@Capability(
    id = "qqnative.setFriendAddRequest", name = "处理加好友请求",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "flag", desc = "请求标识")
@CapabilityParam(name = "approve", desc = "是否同意")
@CapabilityParam(name = "remark", desc = "备注")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.setFriendAddRequest(flag: String, approve: Boolean, remark: String? = null) {
    expandUnit("set_friend_add_request", mapOf("flag" to flag, "approve" to approve, "remark" to remark))
}

/**
 * 设置好友备注
 *
 * @param userId 用户ID
 * @param remark 备注
 */
@Capability(
    id = "qqnative.setFriendRemark", name = "设置好友备注",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "userId", desc = "用户ID")
@CapabilityParam(name = "remark", desc = "备注")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT, defaults = ["userId=sender"])
suspend fun QQNativeBotApi.setFriendRemark(userId: String = this.receiveMessage.sender.id, remark: String) {
    expandUnit("set_friend_remark", mapOf("user_id" to userId, "remark" to remark))
}

/**
 * 获取带分组的好友列表
 */
@Capability(
    id = "qqnative.getFriendsWithCategory", name = "获取带分组的好友列表",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getFriendsWithCategory(): List<QQNativePrivateApiExpand.FriendsWithCategoryItemItem> {
    return expandRequest("get_friends_with_category")
}

/**
 * 获取资料点赞
 *
 * @param userId 用户ID
 * @param start 起始位置
 * @param count 获取数量
 */
@Capability(
    id = "qqnative.getProfileLike", name = "获取资料点赞",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@CapabilityParam(name = "userId", desc = "用户ID")
@CapabilityParam(name = "start", desc = "起始位置")
@CapabilityParam(name = "count", desc = "获取数量")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getProfileLike(
    userId: String? = null,
    start: Long,
    count: Long
): QQNativePrivateApiExpand.ProfileLike {
    return expandRequest("get_profile_like", mapOf("user_id" to userId, "start" to start, "count" to count))
}

/**
 * 获取单向好友列表
 */
@Capability(
    id = "qqnative.getUnidirectionalFriendList", name = "获取单向好友列表",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getUnidirectionalFriendList(): List<QQNativePrivateApiExpand.UnidirectionalFriendItem> {
    return expandRequest("get_unidirectional_friend_list")
}

/**
 * 获取单向好友的一页，nextCookie 原样传入下一次调用
 */
@Capability(
    id = "qqnative.getUnidirectionalFriendPage", name = "获取单向好友的一页，nextCookie 原样传入下一次调用",
    auth = ApiAuth.ADMINISTRATOR, readOnly = true
)
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.getUnidirectionalFriendPage(
    cookie: String = "", count: Int = 99
): QQNativePrivateApiExpand.UnidirectionalFriendPage =
    expandRequest("get_unidirectional_friend_page", mapOf("cookie" to cookie, "count" to count))

/**
 * 设置在线状态
 *
 * @param onlineStatus 在线状态
 * @param battery 电池电量
 */
@Capability(
    id = "qqnative.setOnlineStatus", name = "设置在线状态",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "onlineStatus", desc = "在线状态")
@CapabilityParam(name = "battery", desc = "电池电量")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.setOnlineStatus(onlineStatus: QQNativeOnlineStatus, battery: Int = 0) {
    expandUnit(
        "set_online_status",
        mapOf(
            "status" to onlineStatus.status,
            "ext_status" to onlineStatus.extStatus,
            "battery_status" to battery
        )
    )
}

/**
 * 设置自定义在线状态
 *
 * @param faceId 表情 ID
 * @param faceType 表情类型
 * @param wording 状态文案
 */
@Capability(
    id = "qqnative.setDiyOnlineStatus", name = "设置自定义在线状态",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "faceId", desc = "表情 ID")
@CapabilityParam(name = "faceType", desc = "表情类型")
@CapabilityParam(name = "wording", desc = "状态文案")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.setDiyOnlineStatus(faceId: String, faceType: String = "1", wording: String) {
    expandUnit(
        "set_diy_online_status",
        mapOf("face_id" to faceId, "face_type" to faceType, "wording" to wording)
    )
}

/**
 * 设置QQ头像
 *
 * @param file 头像文件
 */
@Capability(
    id = "qqnative.setQQAvatar", name = "设置QQ头像",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "file", desc = "头像文件")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.setQQAvatar(file: String) {
    expandUnit("set_qq_avatar", mapOf("file" to file))
}

/**
 * 设置个性签名
 *
 * @param longNick 个性签名内容
 */
@Capability(
    id = "qqnative.setSelfLongNick", name = "设置个性签名",
    auth = ApiAuth.ADMINISTRATOR, readOnly = false
)
@CapabilityParam(name = "longNick", desc = "个性签名内容")
@NativeCapabilityPolicy(scope = NativeCapabilityScope.ACCOUNT)
suspend fun QQNativeBotApi.setSelfLongNick(longNick: String) {
    expandUnit("set_self_longnick", mapOf("longNick" to longNick))
}
