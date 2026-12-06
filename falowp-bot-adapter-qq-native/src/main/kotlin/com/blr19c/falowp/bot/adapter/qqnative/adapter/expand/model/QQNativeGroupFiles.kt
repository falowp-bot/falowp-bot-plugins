package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 群文件的原生标识和存储信息，id 可直接用于下载及管理接口
 */
data class QQNativeGroupFile(
    /**
     * 群文件标识，可传入下载及管理接口
     */
    val id: String,

    /**
     * 文件名
     */
    val name: String,

    /**
     * 文件大小，单位为字节
     */
    val size: Long,

    /**
     * 文件业务标识，下载及管理时与文件标识一起使用
     */
    val busId: Long,

    /**
     * 所属群文件目录标识
     */
    val folderId: String,

    /**
     * 上传者 QQ 号
     */
    val uploader: String,

    /**
     * 上传时间，保留 QQ 返回的时间值
     */
    val uploadedAt: Long,

    /**
     * 下载次数
     */
    val downloads: Long,

    /**
     * 所属群号，后续操作使用此群定位
     */
    val groupId: String = ""
)

/**
 * 群文件目录
 */
data class QQNativeGroupFolder(
    /**
     * 群文件目录标识
     */
    val id: String,

    /**
     * 目录名称
     */
    val name: String,

    /**
     * 父目录标识
     */
    val parentId: String,

    /**
     * 创建者 QQ 号
     */
    val creator: String,

    /**
     * 创建时间，保留 QQ 返回的时间值
     */
    val createdAt: Long,

    /**
     * 目录中的文件数量
     */
    val fileCount: Long,

    /**
     * 所属群号，后续操作使用此群定位
     */
    val groupId: String = ""
)

/**
 * 一页群文件，未结束时使用 nextIndex 继续查询
 */
data class QQNativeGroupFilePage(
    /**
     * 本页群文件列表
     */
    val files: List<QQNativeGroupFile>,

    /**
     * 本页群文件目录列表
     */
    val folders: List<QQNativeGroupFolder>,

    /**
     * 下一页起始索引，仅在 complete 为 false 时使用
     */
    val nextIndex: Int,

    /**
     * 是否已读取全部数据
     */
    val complete: Boolean,

    /**
     * 所属群号，后续操作使用此群定位
     */
    val groupId: String = "",

    /**
     * 本次查询的目录标识
     */
    val folderId: String = "",

    /**
     * 每页请求数量
     */
    val count: Int = 100
)

/**
 * QQ 返回的群文件数量和空间用量，容量单位为字节
 */
data class QQNativeGroupFileSpace(
    /**
     * 群文件总数
     */
    val fileCount: Long,

    /**
     * 已使用空间，单位为字节
     */
    val usedSpace: Long,

    /**
     * 总空间，单位为字节
     */
    val totalSpace: Long
)
