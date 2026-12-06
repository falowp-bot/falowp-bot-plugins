package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

import com.fasterxml.jackson.annotation.JsonProperty

/**
 * 群公告图片
 */
data class QQNativeNoticeImage(
    /**
     * 公告图片标识
     */
    val id: String,

    /**
     * 宽度，单位为像素
     */
    val width: Int,

    /**
     * 高度，单位为像素
     */
    val height: Int
)

/**
 * 群公告展示和确认设置
 */
data class QQNativeNoticeSettings(
    /**
     * QQ 返回的编辑群名片提示开关值，接口未返回时为空
     */
    @field:JsonProperty("is_show_edit_card")
    val showEditCard: Int? = null,

    /**
     * QQ 返回的公告提醒时间值，接口未返回时为空
     */
    @field:JsonProperty("remind_ts")
    val remindTime: Long? = null,

    /**
     * QQ 原生公告弹窗类型，接口未返回时为空
     */
    @field:JsonProperty("tip_window_type")
    val tipWindowType: Int? = null,

    /**
     * 是否要求确认公告，0 表示不要求，1 表示要求，接口未返回时为空
     */
    @field:JsonProperty("confirm_required")
    val confirmRequired: Int? = null,

    /**
     * 是否取消置顶，0 表示置顶，1 表示不置顶，接口未返回时为空
     */
    @field:JsonProperty("inst_no_pinned")
    val notPinned: Int? = null
)
