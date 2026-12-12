package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.system.json.Json
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.URLDecoder
import java.nio.file.Files
import java.util.Base64

/**
 * 图片说说及个人相册操作，所有写入均校验账号和资源归属
 */
internal class NativeQzoneAlbums(
    private val self: String,
    private val request: suspend (QzoneCgiRoute, Map<String, String>) -> JsonNode
) {
    private fun base() = mapOf(
        "uin" to self,
        "hostuin" to self,
        "format" to "json",
        "inCharset" to "utf-8",
        "outCharset" to "utf-8",
        "source" to "qzone",
        "plat" to "qzone",
        "qzreferrer" to "https://user.qzone.qq.com/$self/main"
    )

    private fun account(id: String) = require(id == self) { "空间对象属于其他登录账号" }
    private fun owner(id: String) = require(id == self) { "只能修改当前账号的空间内容" }
    private fun identity(value: String) =
        require(value.isNotBlank() && value.length <= 8192 && !value.contains('\t') && !value.contains(',')) { "空间资源标识无效" }

    private fun total(data: JsonNode, key: String): Long? =
        data.get(key)?.asString()?.toLongOrNull()?.takeIf { it >= 0 }

    private fun bo(url: String?): String =
        url?.let { URI(it).rawQuery }?.split('&')?.firstOrNull { it.startsWith("bo=") }
            ?.substringAfter('=')?.let { URLDecoder.decode(it, Charsets.UTF_8) }.orEmpty()

    private fun image(value: JsonNode, forPost: Boolean): QQNativeQzoneImage {
        val album = value.s("albumid")
        val id = value.s("lloc")
        val small = value.s("sloc")
        listOf(album, id, small).forEach(::identity)
        check(value.i("width") > 0 && value.i("height") > 0) { "空间图片缺少尺寸，上传结果未确认完整" }
        val url = value.s("pre").ifBlank { value.s("url") }.takeIf(String::isNotBlank)
        return QQNativeQzoneImage(
            self,
            album,
            id,
            small,
            value.i("type"),
            value.i("width"),
            value.i("height"),
            url,
            bo(url),
            forPost
        )
    }

    private fun album(ref: QQNativeQzoneAlbumReference, row: JsonNode): QQNativeQzoneAlbum = QQNativeQzoneAlbum(
        ref, row.s("name"), row.get("desc")?.asString(), row.get("pre")?.asString(), total(row, "total"),
        row.get("priv")?.asInt(), total(row, "createtime")
    )

    private fun next(start: Int, size: Int, count: Int, total: Long?): Int? {
        check(size > 0 || total == null || start >= total) { "空间分页提前返回空页" }
        return if (total?.let { start + size < it } ?: (size == count)) start + size else null
    }

    private fun albumRef(args: JsonNode): QQNativeQzoneAlbumReference =
        Json.convertValue<QQNativeQzoneAlbumReference>(args.path("album")).also { (val accountId, val userId, val id) ->
            account(accountId); NativeQzoneProtocol.uin(userId); identity(id)
        }

    private fun postRef(args: JsonNode): QQNativeQzonePostReference =
        Json.convertValue<QQNativeQzonePostReference>(args.path("post")).also { (val accountId, val userId, val id) ->
            account(accountId); NativeQzoneProtocol.uin(userId); identity(id)
        }

    /**
     * backUrls 是空间上传协议要求的备用地址字段，不会在本地发起明文请求
     */
    @Suppress("HttpUrlsUsage")
    private suspend fun upload(args: JsonNode): JsonNode {
        val album = args.get("album")?.takeUnless { it.isNull }?.let { albumRef(args) }
        album?.let { owner(it.userId) }
        return withExtensionFile(args.s("file")) { path ->
            require(Files.size(path) in 1..20L * 1024 * 1024) { "空间图片大小必须在 20 MiB 以内" }
            val bytes = Files.newInputStream(path).use { it.readNBytes(20 * 1024 * 1024 + 1) }
            require(bytes.size in 1..20 * 1024 * 1024) { "读取图片时大小发生变化" }
            val form = base() + mapOf(
                "p_uin" to self,
                "zzpaneluin" to self,
                "filename" to path.fileName.toString(),
                "uploadtype" to "1",
                "albumtype" to if (album == null) "7" else "0",
                "exttype" to "0",
                "refer" to if (album == null) "shuoshuo" else "album",
                "output_type" to "jsonhtml",
                "charset" to "utf-8",
                "output_charset" to "utf-8",
                "upload_hd" to "1",
                "hd_width" to "2048",
                "hd_height" to "10000",
                "hd_quality" to "96",
                "base64" to "1",
                "picfile" to Base64.getEncoder().encodeToString(bytes),
                "albumid" to (album?.id ?: ""),
                "jsonhtml_callback" to "callback",
                "zzpanelkey" to "",
                "qzonetoken" to "",
                "backUrls" to "http://upbak.photo.qzone.qq.com/cgi-bin/upload/cgi_upload_image"
            )
            val data = request(QzoneCgiRoute.UPLOAD, form).path("data")
            val result = image(data, album == null)
            check(album == null || result.albumId == album.id) { "空间上传回执相册不匹配" }
            j(result)
        }
    }

    private fun publishForm(
        content: String,
        images: List<QQNativeQzoneImage>,
        visibility: QQNativeQzoneVisibility,
        targets: List<String>
    ): Map<String, String> {
        require(content.length <= 2000 && (content.isNotBlank() || images.isNotEmpty())) { "说说需要正文或图片，正文不能超过 2000 字" }
        require(images.size <= 9) { "图片说说一次最多支持 9 张图片" }
        targets.forEach(NativeQzoneProtocol::uin)
        val selected =
            visibility == QQNativeQzoneVisibility.SELECTED_FRIENDS || visibility == QQNativeQzoneVisibility.EXCLUDE_FRIENDS
        require(if (selected) targets.isNotEmpty() else targets.isEmpty()) { "说说可见范围与好友列表不匹配" }
        images.forEach { (val accountId, val forPost, val albumId, val id, val smallId, val width, val height) ->
            account(accountId); require(forPost) { "请先上传说说图片，不能直接复用个人相册照片" }
            listOf(albumId, id, smallId).forEach(::identity); require(width > 0 && height > 0)
        }
        val form = base() + mapOf(
            "con" to content, "syn_tweet_verson" to "1", "paramstr" to "1", "feedversion" to "1",
            "ver" to "1", "ugc_right" to visibility.webValue.toString(), "to_sign" to "0", "code_version" to "1",
            "pic_template" to if (images.isEmpty()) "" else "tpl-${images.size}-1",
            "richtype" to if (images.isEmpty()) "" else "1", "subrichtype" to if (images.isEmpty()) "" else "1",
            "richval" to images.joinToString("\t") { (val albumId, val id, val smallId, val type, val height, val width) ->
                ",$albumId,$id,$smallId,$type,$height,$width,,$height,$width"
            },
            "pic_bo" to images.joinToString("\t") { it.bo }, "special_url" to ""
        )
        return form + if (selected) mapOf("allow_uins" to targets.joinToString("|")) else emptyMap()
    }

    suspend fun call(operation: String, args: JsonNode): JsonNode = when (operation) {
        "qzone_image_upload" -> upload(args)
        "qzone_image_publish", "qzone_post_edit" -> {
            val images = args.path("images").toList().map { Json.convertValue<QQNativeQzoneImage>(it) }
            val visibility = Json.convertValue<QQNativeQzoneVisibility>(args.path("visibility"))
            val targets = args.path("userIds").toList().map { it.asString() }
            val content = args.s("content")
            val ref = if (operation == "qzone_post_edit") postRef(args).also { owner(it.userId) } else null
            val form = publishForm(content, images, visibility, targets) + (ref?.let {
                mapOf(
                    "tid" to it.id,
                    "ugcright_id" to it.id
                )
            } ?: emptyMap())
            val result = request(if (ref == null) QzoneCgiRoute.PUBLISH else QzoneCgiRoute.EDIT, form)
            val id = ref?.id ?: result.s("tid").ifBlank { result.s("t1_tid") }.ifBlank { result.path("data").s("tid") }
            check(id.isNotBlank()) { "发表回执缺少说说 ID，结果未知，请先查询" }
            j(
                QQNativeQzonePost(
                    QQNativeQzonePostReference(self, self, id),
                    content,
                    images,
                    visibility,
                    targets,
                    total(result, "now")
                )
            )
        }

        "qzone_post_detail" -> {
            val ref = postRef(args)
            val reply = request(QzoneCgiRoute.DETAIL, base() + mapOf("uin" to ref.userId, "tid" to ref.id))
            val data = reply.get("data")?.takeIf { it.isObject && it.has("content") } ?: reply
            check(
                data.has("content") && data.s("tid")
                    .let { it.isEmpty() || it == ref.id }) { "说说详情缺少正文或标识不匹配" }
            check(data.path("video").isMissingNode || data.path("video").isNull || data.path("video").isEmpty) { "视频说说暂不支持编辑" }
            check(data.path("pic").isMissingNode || data.path("pic").isArray) { "说说图片列表格式异常，不能安全编辑" }
            val images = data.path("pic").toList().map { row ->
                val keys = row.s("pic_id").split(',')
                check(keys.size >= 3) { "说说图片缺少编辑标识，不能安全编辑" }
                val url = row.s("smallurl").ifBlank { row.s("url1") }
                image(
                    j(
                        obj(
                            "albumid" to keys[1],
                            "lloc" to keys[2],
                            "sloc" to keys.getOrElse(3) { keys[2] },
                            "type" to row.i("pictype"),
                            "width" to row.i("width"),
                            "height" to row.i("height"),
                            "pre" to url
                        )
                    ), true
                )
            }
            val visibility = QQNativeQzoneVisibility.entries.find { it.webValue == data.i("ugc_right") }
                ?: error("说说详情缺少可见范围，不能安全编辑")
            val targets = data.s("allow_uins").split('|').filter(String::isNotBlank)
            if (visibility in listOf(
                    QQNativeQzoneVisibility.SELECTED_FRIENDS,
                    QQNativeQzoneVisibility.EXCLUDE_FRIENDS
                )
            ) {
                check(targets.isNotEmpty()) { "说说详情未返回可见好友列表，不能安全编辑" }
            }
            j(QQNativeQzonePost(ref, data.s("content"), images, visibility, targets, total(data, "created_time")))
        }

        "qzone_post_delete" -> {
            (val userId, val id) = postRef(args)
            owner(userId)
            val _ = request(QzoneCgiRoute.DELETE, base() + mapOf("tid" to id, "code_version" to "1"))
            j(null)
        }

        "qzone_albums" -> {
            val target = args.s("userId").ifBlank { self }; NativeQzoneProtocol.uin(target)
            args.get("accountId")?.takeUnless { it.isNull }?.let { account(it.asString()) }
            val start = args.i("start")
            val count = args.path("count").asInt(30)
            require(count in 1..100 && start in 0..Int.MAX_VALUE - count)
            val data = request(
                QzoneCgiRoute.ALBUMS, base() + mapOf(
                    "hostUin" to target, "appid" to "4", "mode" to "2", "sortOrder" to "2",
                    "pageStart" to "$start", "pageNum" to "$count", "filter" to "1", "handset" to "4"
                )
            ).path("data")
            val list = when {
                data.path("albumListModeSort").isArray -> data.path("albumListModeSort").toList()
                data.path("albumListModeClass").isArray -> data.path("albumListModeClass").toList().flatMap {
                    check(it.path("albumList").isArray) { "空间相册分类缺少列表" }
                    it.path("albumList").toList()
                }

                data.path("albumList").isArray -> data.path("albumList").toList()
                else -> error("空间相册响应缺少列表")
            }
            val rows = list.map { row ->
                val id = row.s("id"); identity(id); album(
                QQNativeQzoneAlbumReference(
                    self,
                    target,
                    id
                ), row
            )
            }
            val total = total(data, "albumsInUser") ?: total(data, "albumTotal")
            j(
                QQNativeQzoneAlbumPage(
                    rows,
                    total,
                    next(start, rows.size, count, total)?.let { QQNativeQzoneAlbumQuery(self, target, it, count) })
            )
        }

        "qzone_photos" -> {
            val album = albumRef(args)
            val start = args.i("start")
            val count = args.path("count").asInt(30)
            require(count in 1..100 && start in 0..Int.MAX_VALUE - count)
            val data = request(
                QzoneCgiRoute.PHOTOS, base() + mapOf(
                    "hostUin" to album.userId, "topicId" to album.id,
                    "pageStart" to "$start", "pageNum" to "$count", "mode" to "0", "appid" to "4", "noTopic" to "0",
                    "singleurl" to "1", "outstyle" to "json", "json_esc" to "1"
                )
            ).path("data")
            check(data.path("photoList").isArray) { "空间照片响应缺少列表" }
            val rows = data.path("photoList").toList().map { row ->
                val id = row.s("lloc"); identity(id)
                val video = row.path("is_video").asBoolean(false) || row.path("is_video").asInt(0) == 1
                QQNativeQzonePhoto(
                    QQNativeQzonePhotoReference(album, id),
                    row.get("name")?.asString(),
                    row.get("desc")?.asString(),
                    if (video) row.path("video_info").get("download_url")?.asString() else row.get("url")?.asString(),
                    row.get("pre")?.asString(),
                    row.get("width")?.asInt(),
                    row.get("height")?.asInt(),
                    video,
                    row.get("uploadtime")?.asString()
                )
            }
            val total = total(data, "totalInAlbum")
            j(
                QQNativeQzonePhotoPage(
                    rows,
                    total,
                    next(start, rows.size, count, total)?.let { QQNativeQzonePhotoQuery(album, it, count) })
            )
        }

        "qzone_album_create" -> {
            val name = args.s("name"); require(name.isNotBlank() && name.length <= 100)
            val privacy = args.path("privacy").asInt(1); require(
                privacy in listOf(
                    1,
                    3,
                    4
                )
            ) { "相册权限仅支持公开、仅自己和好友" }
            val result = request(
                QzoneCgiRoute.CREATE_ALBUM,
                base() + mapOf(
                    "hostUin" to self,
                    "albumname" to name,
                    "albumdesc" to args.s("description"),
                    "priv" to "$privacy"
                )
            )
            val data = result.path("data")
            val id = data.s("id").ifBlank { data.s("albumid") }.ifBlank { result.s("albumid") }
            check(id.isNotBlank()) { "空间未返回相册 ID，请查询后确认创建结果" }
            j(
                QQNativeQzoneAlbum(
                    QQNativeQzoneAlbumReference(self, self, id),
                    name,
                    args.s("description"),
                    data.get("pre")?.asString(),
                    null,
                    privacy,
                    null
                )
            )
        }

        "qzone_album_delete" -> {
            (val userId, val id) = albumRef(args)
            owner(userId)
            val _ = request(QzoneCgiRoute.DELETE_ALBUM, base() + mapOf("hostUin" to self, "topicId" to id))
            j(null)
        }

        "qzone_photo_delete" -> {
            (val album, val id) = Json.convertValue<QQNativeQzonePhotoReference>(args.path("photo"))
            account(album.accountId)
            owner(album.userId)
            identity(album.id)
            identity(id)
            val _ = request(
                QzoneCgiRoute.DELETE_PHOTO,
                base() + mapOf("hostUin" to self, "topicId" to album.id, "lloc" to id)
            )
            j(null)
        }

        else -> error("未知空间相册或说说操作")
    }
}
