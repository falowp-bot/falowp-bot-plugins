package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import kotlin.test.*

class QzoneAlbumsTest {
    private class Fixture {
        val calls = mutableListOf<Pair<QzoneCgiRoute, Map<String, String>>>()
        var reply: (QzoneCgiRoute, Map<String, String>) -> JsonNode = { _, _ -> j(obj("code" to 0)) }
        val service = NativeQzoneAlbums("123") { route, args -> calls.add(route to args); reply(route, args) }
        suspend fun call(operation: String, vararg values: Pair<String, Any?>): JsonNode =
            service.call(operation, j(obj(*values)))
    }

    private val image = QQNativeQzoneImage(
        "123",
        "album",
        "large",
        "small",
        1000,
        640,
        480,
        "https://example.com/p?bo=x&extra=1",
        "x",
        true
    )
    private val post = QQNativeQzonePostReference("123", "123", "post")
    private val album = QQNativeQzoneAlbumReference("123", "123", "album")

    @Test
    fun parsesJsonAndWrappedCallbacksWithoutExecutingScript() {
        for (text in listOf(
            """{"code":0,"data":{"text":"a}b"}}""", """callback({code:0,data:{text:'a}b'}});""",
            """<html><script>frameElement.callback({ret:0,data:{text:"a}b"}});</script></html>"""
        )) {
            assertEquals("a}b", NativeQzoneCgiProtocol.parse(text).path("data").s("text"))
        }
        for (text in listOf(
            "",
            "callback({data:{}})",
            "callback({code:0,ret:-1})",
            "callback({code:-3,msg:'p_skey=secret'})",
            "callback({code:0}",
            "callback({code:0,subcode:3})"
        )) {
            val failure = assertFails { NativeQzoneCgiProtocol.parse(text) }
            assertFalse(failure.message.orEmpty().contains("secret"))
        }
    }

    @Test
    fun imagePublishAndEditKeepUploadedIdentifiersAndAudience(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        f.reply = { _, _ -> j(obj("code" to 0, "tid" to "post")) }
        val result = Json.convertValue<QQNativeQzonePost>(
            f.call(
                "qzone_image_publish", "content" to "图片", "images" to listOf(image),
                "visibility" to QQNativeQzoneVisibility.SELECTED_FRIENDS, "userIds" to listOf("456")
            )
        )
        assertEquals(post, result.reference)
        assertEquals(listOf(image), result.images)
        assertEquals(",album,large,small,1000,480,640,,480,640", f.calls.single().second["richval"])
        assertEquals("16", f.calls.single().second["ugc_right"])
        assertEquals("456", f.calls.single().second["allow_uins"])
        f.call(
            "qzone_post_edit", "post" to result.reference, "content" to "修改正文", "images" to result.images,
            "visibility" to result.visibility, "userIds" to result.userIds
        )
        assertEquals(QzoneCgiRoute.EDIT, f.calls.last().first)
        assertEquals("post", f.calls.last().second["ugcright_id"])
        assertEquals(f.calls.first().second["richval"], f.calls.last().second["richval"])
        assertEquals("x", f.calls.last().second["pic_bo"])
        f.call("qzone_post_delete", "post" to result.reference)
        assertEquals(QzoneCgiRoute.DELETE, f.calls.last().first)
    }

    @Test
    fun invalidOrForeignObjectsFailBeforeAnyMutation(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        assertFailsWith<IllegalArgumentException> {
            f.call(
                "qzone_post_delete",
                "post" to post.copy(accountId = "999")
            )
        }
        assertFailsWith<IllegalArgumentException> { f.call("qzone_post_delete", "post" to post.copy(userId = "999")) }
        assertFailsWith<IllegalArgumentException> {
            f.call(
                "qzone_album_delete",
                "album" to album.copy(userId = "999")
            )
        }
        for (images in listOf(
            listOf(image.copy(accountId = "999")),
            listOf(image.copy(forPost = false)),
            List(10) { image })) {
            assertFailsWith<IllegalArgumentException> {
                f.call(
                    "qzone_image_publish", "content" to "x", "images" to images,
                    "visibility" to QQNativeQzoneVisibility.PUBLIC, "userIds" to emptyList<String>()
                )
            }
        }
        assertTrue(f.calls.isEmpty())
    }

    @Test
    fun albumAndPhotoPagesCarryScopeAndHandleEmptyFailures(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        f.reply = { route, _ ->
            when (route) {
                QzoneCgiRoute.ALBUMS -> j(
                    obj(
                        "data" to obj(
                            "albumListModeSort" to listOf(
                                obj(
                                    "id" to "album",
                                    "name" to "相册"
                                )
                            ), "albumsInUser" to 2
                        )
                    )
                )

                else -> j(
                    obj(
                        "data" to obj(
                            "photoList" to listOf(
                                obj(
                                    "lloc" to "photo",
                                    "name" to "照片",
                                    "url" to "https://example.com/p"
                                )
                            ), "totalInAlbum" to 1
                        )
                    )
                )
            }
        }
        val page = Json.convertValue<QQNativeQzoneAlbumPage>(
            f.call(
                "qzone_albums",
                "userId" to "456",
                "count" to 1,
                "start" to 0
            )
        )
        assertEquals("456", page.albums.single().reference.userId)
        assertEquals(QQNativeQzoneAlbumQuery("123", "456", 1, 1), page.next)
        val photos = Json.convertValue<QQNativeQzonePhotoPage>(
            f.call(
                "qzone_photos",
                "album" to page.albums.single().reference,
                "count" to 1
            )
        )
        assertEquals(page.albums.single().reference, photos.photos.single().reference.album)
        assertNull(photos.next)
        assertEquals("456", f.calls.last().second["hostUin"])
        assertEquals("123", f.calls.last().second["uin"])
        f.reply = { _, _ -> j(obj("data" to obj("albumListModeSort" to emptyList<Any>(), "albumsInUser" to 2))) }
        assertFailsWith<IllegalStateException> { f.call("qzone_albums", "count" to 1) }
        f.reply = { _, _ -> j(obj("data" to obj())) }
        assertFailsWith<IllegalStateException> { f.call("qzone_photos", "album" to album) }
    }

    @Test
    fun uploadReceiptCanPublishOrDeleteAndBoStopsAtQueryBoundary(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        val file = Files.createTempFile("qzone-image-test", ".png")
        try {
            Files.write(file, byteArrayOf(1, 2, 3))
            f.reply = { _, _ ->
                j(
                    obj(
                        "data" to obj(
                            "albumid" to "album", "lloc" to "large", "sloc" to "small", "width" to 640, "height" to 480,
                            "type" to 1000, "pre" to "https://example.com/p?bo=x%2By&other=z"
                        )
                    )
                )
            }
            val uploaded =
                Json.convertValue<QQNativeQzoneImage>(f.call("qzone_image_upload", "file" to file.toUri().toString()))
            assertEquals("x+y", uploaded.bo)
            assertTrue(uploaded.forPost)
            assertEquals("AQID", f.calls.single().second["picfile"])
            assertEquals("7", f.calls.single().second["albumtype"])
            val personal = Json.convertValue<QQNativeQzoneImage>(
                f.call(
                    "qzone_image_upload",
                    "file" to file.toString(),
                    "album" to album
                )
            )
            assertFalse(personal.forPost)
            assertEquals("0", f.calls.last().second["albumtype"])
            f.call("qzone_photo_delete", "photo" to QQNativeQzonePhotoReference(album, personal.id))
            assertEquals("large", f.calls.last().second["lloc"])
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun createReceiptFeedsPhotoQueryAndDeletion(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        f.reply = { _, _ -> j(obj("data" to obj("id" to "created"))) }
        val result = Json.convertValue<QQNativeQzoneAlbum>(
            f.call(
                "qzone_album_create",
                "name" to "测试相册",
                "description" to "说明",
                "privacy" to 3
            )
        )
        assertEquals("created", result.reference.id)
        assertEquals(3, result.privacy)
        f.call("qzone_album_delete", "album" to result.reference)
        assertEquals("created", f.calls.last().second["topicId"])
        f.reply = { _, _ -> j(obj()) }
        assertFailsWith<IllegalStateException> { f.call("qzone_album_create", "name" to "无回执") }
        assertEquals(3, f.calls.size)
    }

    @Test
    fun editableDetailsNeverInventMissingImageMetadataOrPrivacy(): Unit = runBlocking(Dispatchers.IO) {
        val f = Fixture()
        f.reply = { _, _ ->
            j(
                obj(
                    "tid" to "post", "content" to "原文", "ugc_right" to 64,
                    "pic" to listOf(
                        obj(
                            "pic_id" to ",album,large",
                            "pictype" to 1000,
                            "width" to 640,
                            "height" to 480,
                            "smallurl" to "https://example.com/p?bo=x"
                        )
                    )
                )
            )
        }
        val snapshot = Json.convertValue<QQNativeQzonePost>(f.call("qzone_post_detail", "post" to post))
        assertEquals(QQNativeQzoneVisibility.SELF, snapshot.visibility)
        assertEquals("large", snapshot.images.single().id)
        f.reply = { _, _ -> j(obj("content" to "原文", "pic" to emptyList<Any>())) }
        assertFailsWith<IllegalStateException> { f.call("qzone_post_detail", "post" to post) }
        f.reply = { _, _ -> j(obj("content" to "原文", "ugc_right" to 1, "pic" to listOf(obj("url" to "only-url")))) }
        assertFailsWith<IllegalStateException> { f.call("qzone_post_detail", "post" to post) }
    }
}
