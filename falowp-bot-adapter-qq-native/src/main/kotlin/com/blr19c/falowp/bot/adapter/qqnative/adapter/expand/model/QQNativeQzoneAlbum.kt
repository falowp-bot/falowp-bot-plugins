package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 说说定位信息，绑定操作账号和作者
 */
data class QQNativeQzonePostReference(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 说说作者 QQ 号
     */
    val userId: String,

    /**
     * 说说标识，用于编辑和删除
     */
    val id: String
)

/**
 * 可供编辑和删除的说说快照，图片保留重发所需的上传标识
 */
data class QQNativeQzonePost(
    /**
     * 编辑和删除说说所需的定位信息
     */
    val reference: QQNativeQzonePostReference,

    /**
     * 正文内容
     */
    val content: String,

    /**
     * 说说附带的图片，保留再次提交所需的上传标识
     */
    val images: List<QQNativeQzoneImage>,

    /**
     * 说说的可见范围
     */
    val visibility: QQNativeQzoneVisibility,

    /**
     * 指定可见或排除可见的用户 QQ 号，其他可见范围下为空列表
     */
    val userIds: List<String>,

    /**
     * 发布时间，Unix 时间戳，单位为秒，接口未返回时为空
     */
    val time: Long?
)

/**
 * 已上传的空间图片，可直接用于图片说说或作为照片删除
 */
data class QQNativeQzoneImage(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 相册标识
     */
    val albumId: String,

    /**
     * 原图位置标识 lloc，用于发布和删除
     */
    val id: String,

    /**
     * 缩略图位置标识 sloc，用于发布说说
     */
    val smallId: String,

    /**
     * 上传接口返回的图片类型值
     */
    val type: Int,

    /**
     * 宽度，单位为像素
     */
    val width: Int,

    /**
     * 高度，单位为像素
     */
    val height: Int,

    /**
     * 已上传图片的访问地址，接口未返回时为空
     */
    val url: String?,

    /**
     * 图片预览参数，发布说说时原样提交
     */
    val bo: String,

    /**
     * 是否为说说附件上传，为 false 时属于个人相册上传
     */
    val forPost: Boolean
)

/**
 * 个人相册定位信息
 */
data class QQNativeQzoneAlbumReference(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 相册所有者 QQ 号
     */
    val userId: String,

    /**
     * 个人相册标识，用于查询、上传和删除
     */
    val id: String
)

/**
 * 个人相册，查询、上传及删除可直接传入 reference
 */
data class QQNativeQzoneAlbum(
    /**
     * 相册的完整定位信息，可传入相册管理接口
     */
    val reference: QQNativeQzoneAlbumReference,

    /**
     * 相册名称
     */
    val name: String,

    /**
     * 相册描述，接口未返回时为空
     */
    val description: String?,

    /**
     * 相册封面地址，接口未返回时为空
     */
    val coverUrl: String?,

    /**
     * 相册中的照片数量，接口未返回时为空
     */
    val photoCount: Long?,

    /**
     * 空间接口返回的相册权限值，接口未返回时为空
     */
    val privacy: Int?,

    /**
     * 创建时间，保留接口返回的时间值，接口未返回时为空
     */
    val createdAt: Long?
)

/**
 * 个人相册照片的定位信息
 */
data class QQNativeQzonePhotoReference(
    /**
     * 所属相册的完整定位信息
     */
    val album: QQNativeQzoneAlbumReference,

    /**
     * 照片标识，用于删除照片
     */
    val id: String
)

/**
 * 个人相册照片或视频，视频下载地址与封面分别记录
 */
data class QQNativeQzonePhoto(
    /**
     * 照片及所属相册的完整定位信息
     */
    val reference: QQNativeQzonePhotoReference,

    /**
     * 照片或视频名称，接口未返回时为空
     */
    val name: String?,

    /**
     * 照片或视频描述，接口未返回时为空
     */
    val description: String?,

    /**
     * 照片原图或视频资源地址，接口未返回时为空
     */
    val url: String?,

    /**
     * 缩略图或视频封面地址，接口未返回时为空
     */
    val thumbnail: String?,

    /**
     * 宽度，单位为像素，接口未返回时为空
     */
    val width: Int?,

    /**
     * 高度，单位为像素，接口未返回时为空
     */
    val height: Int?,

    /**
     * 是否为视频
     */
    val video: Boolean,

    /**
     * 上传时间，保留接口返回的日期时间文本，接口未返回时为空
     */
    val uploadedAt: String?
)

/**
 * 相册列表的续页请求，包含原始查询范围
 */
data class QQNativeQzoneAlbumQuery(
    /**
     * 绑定的登录账号 QQ 号，后续操作需使用同一账号
     */
    val accountId: String,

    /**
     * 目标用户 QQ 号
     */
    val userId: String,

    /**
     * 分页起始偏移，从 0 开始
     */
    val start: Int,

    /**
     * 每页请求数量
     */
    val count: Int
)

/**
 * 一页个人相册，next 为空时已读完
 */
data class QQNativeQzoneAlbumPage(
    /**
     * 本页相册列表
     */
    val albums: List<QQNativeQzoneAlbum>,

    /**
     * 接口返回的相册总数，接口未返回时为空
     */
    val total: Long?,

    /**
     * 下一页请求，为空表示已读完
     */
    val next: QQNativeQzoneAlbumQuery?
)

/**
 * 照片列表的续页请求
 */
data class QQNativeQzonePhotoQuery(
    /**
     * 所属相册的完整定位信息
     */
    val album: QQNativeQzoneAlbumReference,

    /**
     * 分页起始偏移，从 0 开始
     */
    val start: Int,

    /**
     * 每页请求数量
     */
    val count: Int
)

/**
 * 一页个人照片，next 为空时已读完
 */
data class QQNativeQzonePhotoPage(
    /**
     * 本页照片和视频列表
     */
    val photos: List<QQNativeQzonePhoto>,

    /**
     * 接口返回的照片和视频总数，接口未返回时为空
     */
    val total: Long?,

    /**
     * 下一页请求，为空表示已读完
     */
    val next: QQNativeQzonePhotoQuery?
)
