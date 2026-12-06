// 扩展入口供业务插件调用
@file:Suppress("unused")

package com.blr19c.falowp.bot.adapter.qqnative.adapter.expand

import com.blr19c.falowp.bot.system.api.ApiAuth
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapabilityScope
import com.blr19c.falowp.bot.adapter.qqnative.adapter.capability.NativeCapability
import com.blr19c.falowp.bot.adapter.qqnative.adapter.QQNativeBotApi
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import java.nio.file.Path
import java.net.URI

/**
 * 查询好友动态，nextCursor 为空时读取第一页
 */
@NativeCapability(
    "getQzoneFriendFeeds",
    "查询好友动态，nextCursor 为空时读取第一页",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneFriendFeeds(nextCursor: String? = null): QQNativeQzoneFeedPage =
    expandRequest("qzone_friends", mapOf("cursor" to nextCursor))

/**
 * 查询指定用户的说说，userId 为空时查询当前账号
 */
@NativeCapability(
    "getQzonePosts",
    "查询指定用户的说说，userId 为空时查询当前账号",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzonePosts(userId: String? = null, nextCursor: String? = null): QQNativeQzoneFeedPage =
    expandRequest("qzone_posts", mapOf("userId" to userId, "cursor" to nextCursor))

/**
 * 查询动态详情，reference 使用列表返回的完整引用
 */
@NativeCapability(
    "getQzoneFeed",
    "查询动态详情，reference 使用列表返回的完整引用",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneFeed(reference: QQNativeQzoneReference): QQNativeQzoneFeed =
    expandRequest("qzone_detail", mapOf("reference" to reference))

/**
 * 发表文字说说，部分好友可见或不可见时必须指定 userIds
 */
@NativeCapability(
    "publishQzonePost",
    "发表文字说说，部分好友可见或不可见时必须指定 userIds",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.publishQzonePost(
    content: String, visibility: QQNativeQzoneVisibility = QQNativeQzoneVisibility.PUBLIC,
    userIds: List<String> = emptyList()
): QQNativeQzonePost = expandRequest(
    "qzone_publish", mapOf("content" to content, "visibility" to visibility.flag, "userIds" to userIds)
)

/**
 * 设置动态点赞状态
 */
@NativeCapability(
    "setQzoneLike",
    "设置动态点赞状态",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.setQzoneLike(reference: QQNativeQzoneReference, enabled: Boolean = true) =
    expandUnit("qzone_like", mapOf("reference" to reference, "enabled" to enabled))

/**
 * 评论空间动态
 */
@NativeCapability(
    "commentQzoneFeed",
    "评论空间动态",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.commentQzoneFeed(reference: QQNativeQzoneReference, content: String): QQNativeQzoneComment =
    expandRequest("qzone_comment", mapOf("reference" to reference, "content" to content))

/**
 * 回复查询结果中的评论
 */
@NativeCapability(
    "replyQzoneComment",
    "回复查询结果中的评论",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.replyQzoneComment(
    reference: QQNativeQzoneReference, comment: QQNativeQzoneComment, content: String
): QQNativeQzoneComment = expandRequest(
    "qzone_reply", mapOf("reference" to reference, "comment" to comment, "content" to content)
)

/**
 * 分页查询动态评论，续页时使用上一页的 reference 和 nextCursor
 */
@NativeCapability(
    "getQzoneComments",
    "分页查询动态评论，续页时使用上一页的 reference 和 nextCursor",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneComments(
    reference: QQNativeQzoneReference, nextCursor: String? = null
): QQNativeQzoneCommentPage = expandRequest("qzone_comments", mapOf("reference" to reference, "cursor" to nextCursor))

/**
 * 分页查询评论下的回复，comment 使用最初查询到的完整评论
 */
@NativeCapability(
    "getQzoneReplies",
    "分页查询评论下的回复，comment 使用最初查询到的完整评论",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneReplies(
    reference: QQNativeQzoneReference, comment: QQNativeQzoneComment, nextCursor: String? = null
): QQNativeQzoneCommentPage = expandRequest(
    "qzone_replies", mapOf("reference" to reference, "comment" to comment, "cursor" to nextCursor)
)


/**
 * 上传说说配图，返回值可直接传入图片说说发布接口
 */
@NativeCapability(
    "uploadQzonePostImage",
    "上传说说配图，返回值可直接传入图片说说发布接口",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.uploadQzonePostImage(file: URI): QQNativeQzoneImage =
    expandRequest("qzone_image_upload", mapOf("file" to file.toString()))

/**
 * 上传本地说说配图
 */
suspend fun QQNativeBotApi.uploadQzonePostImage(file: Path): QQNativeQzoneImage = uploadQzonePostImage(file.toUri())

/**
 * 发布图片说说，images 使用当前账号上传的说说配图
 */
@NativeCapability(
    "publishQzoneImagePost",
    "发布图片说说，images 使用当前账号上传的说说配图",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.publishQzoneImagePost(
    content: String, images: List<QQNativeQzoneImage>,
    visibility: QQNativeQzoneVisibility = QQNativeQzoneVisibility.PUBLIC, userIds: List<String> = emptyList()
): QQNativeQzonePost = expandRequest(
    "qzone_image_publish",
    mapOf("content" to content, "images" to images, "visibility" to visibility, "userIds" to userIds)
)

/**
 * 将动态引用转换为说说引用，非说说动态不能用于编辑或删除
 */
fun QQNativeQzoneReference.postReference(): QQNativeQzonePostReference = QQNativeQzonePostReference(
    accountId, requireNotNull(userId) { "动态缺少作者" }, requireNotNull(postId) { "当前动态没有说说标识" })

/**
 * 获取可编辑说说快照，缺少图片或可见范围信息时明确失败
 */
@NativeCapability(
    "getQzonePost",
    "获取可编辑说说快照，缺少图片或可见范围信息时明确失败",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzonePost(post: QQNativeQzonePostReference): QQNativeQzonePost =
    expandRequest("qzone_post_detail", mapOf("post" to post))

/**
 * 编辑说说，默认保留传入快照的图片、可见范围及指定好友列表
 */
@NativeCapability(
    "editQzonePost",
    "编辑说说，默认保留传入快照的图片、可见范围及指定好友列表",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.editQzonePost(
    post: QQNativeQzonePost, content: String,
    images: List<QQNativeQzoneImage> = post.images, visibility: QQNativeQzoneVisibility = post.visibility,
    userIds: List<String> = post.userIds
): QQNativeQzonePost = expandRequest(
    "qzone_post_edit", mapOf(
        "post" to post.reference, "content" to content,
        "images" to images, "visibility" to visibility, "userIds" to userIds
    )
)

/**
 * 删除当前账号的说说
 */
@NativeCapability(
    "deleteQzonePost",
    "删除当前账号的说说",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.deleteQzonePost(post: QQNativeQzonePostReference) =
    expandUnit("qzone_post_delete", mapOf("post" to post))

/**
 * 查询个人相册的第一页
 */
@NativeCapability(
    "getQzoneAlbums",
    "查询个人相册的第一页",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneAlbums(userId: String? = null, count: Int = 30): QQNativeQzoneAlbumPage =
    expandRequest("qzone_albums", mapOf("userId" to userId, "count" to count, "start" to 0))

/**
 * 使用上一页的 next 继续查询个人相册
 */
@NativeCapability(
    "getQzoneAlbums.next_QQNativeQzoneAlbumQuery",
    "使用上一页的 next 继续查询个人相册",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzoneAlbums(next: QQNativeQzoneAlbumQuery): QQNativeQzoneAlbumPage =
    expandRequest(
        "qzone_albums",
        mapOf("accountId" to next.accountId, "userId" to next.userId, "count" to next.count, "start" to next.start)
    )

/**
 * 查询相册照片的第一页
 */
@NativeCapability(
    "getQzonePhotos",
    "查询相册照片的第一页",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzonePhotos(album: QQNativeQzoneAlbumReference, count: Int = 30): QQNativeQzonePhotoPage =
    expandRequest("qzone_photos", mapOf("album" to album, "count" to count, "start" to 0))

/**
 * 使用上一页的 next 继续查询照片
 */
@NativeCapability(
    "getQzonePhotos.next_QQNativeQzonePhotoQuery",
    "使用上一页的 next 继续查询照片",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.getQzonePhotos(next: QQNativeQzonePhotoQuery): QQNativeQzonePhotoPage =
    expandRequest("qzone_photos", mapOf("album" to next.album, "count" to next.count, "start" to next.start))

/**
 * 创建个人相册，privacy 为 1 公开、3 仅自己、4 好友可见
 */
@NativeCapability(
    "createQzoneAlbum",
    "创建个人相册，privacy 为 1 公开、3 仅自己、4 好友可见",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.createQzoneAlbum(
    name: String,
    description: String = "",
    privacy: Int = 1
): QQNativeQzoneAlbum =
    expandRequest("qzone_album_create", mapOf("name" to name, "description" to description, "privacy" to privacy))

/**
 * 删除当前账号的个人相册及其中照片
 */
@NativeCapability(
    "deleteQzoneAlbum",
    "删除当前账号的个人相册及其中照片",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.deleteQzoneAlbum(album: QQNativeQzoneAlbumReference) =
    expandUnit("qzone_album_delete", mapOf("album" to album))

/**
 * 上传照片到当前账号的个人相册
 */
@NativeCapability(
    "uploadQzonePhoto",
    "上传照片到当前账号的个人相册",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.uploadQzonePhoto(album: QQNativeQzoneAlbumReference, file: URI): QQNativeQzoneImage =
    expandRequest("qzone_image_upload", mapOf("album" to album, "file" to file.toString()))

/**
 * 上传本地照片到个人相册
 */
suspend fun QQNativeBotApi.uploadQzonePhoto(album: QQNativeQzoneAlbumReference, file: Path): QQNativeQzoneImage =
    uploadQzonePhoto(album, file.toUri())

/**
 * 删除当前账号的个人照片
 */
@NativeCapability(
    "deleteQzonePhoto",
    "删除当前账号的个人照片",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = false
)
suspend fun QQNativeBotApi.deleteQzonePhoto(photo: QQNativeQzonePhotoReference) =
    expandUnit("qzone_photo_delete", mapOf("photo" to photo))

/**
 * 将上传结果转换为照片引用，供删除等后续操作使用
 */
fun QQNativeQzoneImage.photoReference(): QQNativeQzonePhotoReference =
    QQNativeQzonePhotoReference(QQNativeQzoneAlbumReference(accountId, accountId, albumId), id)

/**
 * 使用上一页的查询范围读取下一页动态
 */
@NativeCapability(
    "nextQzoneFeeds",
    "使用上一页的查询范围读取下一页动态",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.nextQzoneFeeds(page: QQNativeQzoneFeedPage): QQNativeQzoneFeedPage {
    require(page.query.accountId == self().id) { "动态分页属于其他登录账号" }
    val cursor = requireNotNull(page.nextCursor) { "动态已读完" }
    return if (page.query.friends) getQzoneFriendFeeds(cursor) else getQzonePosts(page.query.userId, cursor)
}

/**
 * 使用上一页的引用和游标继续查询评论
 */
@NativeCapability(
    "nextQzoneComments",
    "使用上一页的引用和游标继续查询评论",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.nextQzoneComments(page: QQNativeQzoneCommentPage): QQNativeQzoneCommentPage =
    getQzoneComments(page.reference, requireNotNull(page.nextCursor) { "评论已读完" })


/**
 * 回复返回的评论，自动使用其所属动态
 */
suspend fun QQNativeBotApi.replyQzoneComment(comment: QQNativeQzoneComment, content: String): QQNativeQzoneComment =
    replyQzoneComment(requireNotNull(comment.reference) { "评论缺少所属动态" }, comment, content)

/**
 * 查询返回评论的子回复
 */
suspend fun QQNativeBotApi.getQzoneReplies(
    comment: QQNativeQzoneComment,
    nextCursor: String? = null
): QQNativeQzoneCommentPage =
    getQzoneReplies(requireNotNull(comment.reference) { "评论缺少所属动态" }, comment, nextCursor)

/**
 * 删除发表或编辑得到的说说
 */
suspend fun QQNativeBotApi.deleteQzonePost(post: QQNativeQzonePost) = deleteQzonePost(post.reference)

/**
 * 删除查询或创建得到的个人相册
 */
suspend fun QQNativeBotApi.deleteQzoneAlbum(album: QQNativeQzoneAlbum) = deleteQzoneAlbum(album.reference)

/**
 * 删除查询得到的个人照片
 */
suspend fun QQNativeBotApi.deleteQzonePhoto(photo: QQNativeQzonePhoto) = deleteQzonePhoto(photo.reference)

/**
 * 删除上传回执对应的照片
 */
suspend fun QQNativeBotApi.deleteQzonePhoto(image: QQNativeQzoneImage) = deleteQzonePhoto(image.photoReference())


/**
 * 使用上一页保存的父评论继续查询回复
 */
@NativeCapability(
    "nextQzoneReplies",
    "使用上一页保存的父评论继续查询回复",
    auth = ApiAuth.ADMINISTRATOR,
    scope = NativeCapabilityScope.ACCOUNT,
    readOnly = true
)
suspend fun QQNativeBotApi.nextQzoneReplies(page: QQNativeQzoneCommentPage): QQNativeQzoneCommentPage =
    getQzoneReplies(
        page.reference,
        requireNotNull(page.parent) { "当前不是回复分页" },
        requireNotNull(page.nextCursor) { "回复已读完" })
