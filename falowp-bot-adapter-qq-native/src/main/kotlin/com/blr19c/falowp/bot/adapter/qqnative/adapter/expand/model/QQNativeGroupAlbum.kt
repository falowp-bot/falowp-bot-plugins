package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model

/**
 * 群相册位置
 */
data class QQNativeGroupAlbumReference(
    /**
     * 所属群号，后续操作使用此群定位
     */
    val groupId: String,

    /**
     * 相册标识
     */
    val albumId: String
)

/**
 * 群相册媒体位置，batchId 供点赞时定位上传批次
 */
data class QQNativeGroupAlbumMediaReference(
    /**
     * 所属相册的完整定位信息
     */
    val album: QQNativeGroupAlbumReference,

    /**
     * 媒体标识，用于评论和点赞
     */
    val mediaId: String,

    /**
     * 上传批次标识，用于定位本批媒体
     */
    val batchId: String
)

/**
 * 一页群相册媒体，next 为空时已读完
 */
data class QQNativeGroupAlbumMediaPage(
    /**
     * 本页群相册媒体列表
     */
    val media: List<QQNativeGroupApiExpand.AlbumMedia>,

    /**
     * 下一页请求，为空表示已读完
     */
    val next: QQNativeGroupAlbumQuery?
)

/**
 * 群相册续页请求
 */
data class QQNativeGroupAlbumQuery(
    /**
     * 所属相册的完整定位信息
     */
    val album: QQNativeGroupAlbumReference,

    /**
     * 原生分页上下文，续页时原样传回
     */
    val attachInfo: String
)

/**
 * 群相册评论回执
 */
data class QQNativeGroupAlbumComment(
    /**
     * 新建评论的标识
     */
    val id: String,

    /**
     * 被评论媒体的完整定位信息
     */
    val media: QQNativeGroupAlbumMediaReference,

    /**
     * 正文内容
     */
    val content: String
)

/**
 * 群相册上传回执，使用批次继续查询上传的媒体
 */
data class QQNativeGroupAlbumUpload(
    /**
     * 所属相册的完整定位信息
     */
    val album: QQNativeGroupAlbumReference,

    /**
     * 上传批次标识，用于定位本批媒体
     */
    val batchId: String,

    /**
     * 上传文件大小，单位为字节
     */
    val size: Long
)
