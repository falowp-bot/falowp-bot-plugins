package com.blr19c.falowp.bot.adapter.qqnative.adapter

import com.blr19c.falowp.bot.adapter.qqnative.RecordingAccount
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.*
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.*
import com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi.*
import com.blr19c.falowp.bot.system.api.BotSelf
import com.blr19c.falowp.bot.system.api.ReceiveMessage
import com.blr19c.falowp.bot.system.api.SendMessage
import kotlinx.coroutines.runBlocking
import kotlin.reflect.jvm.kotlinFunction
import java.lang.reflect.Modifier
import kotlin.test.*

class QQNativeExpandFlowTest {
    @Test
    fun imagePostReceiptCanEditAndDeleteThroughPublicApi(): Unit = runBlocking {
        val calls = mutableListOf<Pair<QzoneCgiRoute, Map<String, String>>>()
        val albums = NativeQzoneAlbums("123") { route, parameters ->
            calls.add(route to parameters)
            j(obj("code" to 0, "tid" to "post"))
        }
        val account =
            RecordingAccount("123", "test", extension = { op, parameters -> albums.call(op, j(parameters)) }).account
        val api = QQNativeBotApi(ReceiveMessage.empty().copy(self = BotSelf.Default("123")), javaClass.kotlin, account)
        val image = QQNativeQzoneImage("123", "album", "large", "small", 1000, 800, 600, null, "bo", true)
        val posted = api.publishQzoneImagePost("图片正文", listOf(image), QQNativeQzoneVisibility.SELF)
        val edited = api.editQzonePost(posted, "更新正文")
        assertEquals(posted.images, edited.images)
        assertEquals(posted.visibility, edited.visibility)
        api.deleteQzonePost(edited)
        assertEquals(listOf(QzoneCgiRoute.PUBLISH, QzoneCgiRoute.EDIT, QzoneCgiRoute.DELETE), calls.map { it.first })
        assertEquals("64", calls[1].second["ugc_right"])
        assertEquals("post", calls[2].second["tid"])
    }

    @Test
    fun cardResultIsDirectlySendableWithoutExtractingJson(): Unit = runBlocking {
        val account = RecordingAccount("123", "test", extension = { _, _ ->
            j(
                obj(
                    "app" to "com.tencent.miniapp_01",
                    "prompt" to "分享",
                    "meta" to obj(
                        "detail_1" to obj(
                            "title" to "卡片",
                            "desc" to "说明",
                            "qqdocurl" to "https://example.com"
                        )
                    )
                )
            )
        }).account
        val api = QQNativeBotApi(ReceiveMessage.empty().copy(self = BotSelf.Default("123")), javaClass.kotlin, account)
        val card = api.getMiniAppArk("bilibili", "title", "desc", "pic", "url")
        assertEquals("卡片", card.title)
        assertEquals("分享", card.prompt)
        assertEquals("https://example.com", card.url)
        val chain = SendMessage.builder().customCardMessage(card).build()
        assertSame(card, chain.messageList.single())
    }

    @Test
    fun groupFileObjectsRetainGroupWhenUsedFromSchedulingContext(): Unit = runBlocking {
        val calls = mutableListOf<Pair<String, Map<String, Any?>>>()
        val account = RecordingAccount("123", "test", extension = { op, args ->
            calls.add(op to args)
            when (op) {
                "group_files_list" -> j(
                    obj(
                        "files" to listOf(
                            obj(
                                "id" to "file", "name" to "test", "size" to 10,
                                "busId" to 1, "folderId" to "/", "uploader" to "5", "uploadedAt" to 1, "downloads" to 0
                            )
                        ),
                        "folders" to emptyList<Any>(), "nextIndex" to 10, "complete" to false
                    )
                )

                else -> j(null)
            }
        }).account
        val api = QQNativeBotApi(ReceiveMessage.empty().copy(self = BotSelf.Default("123")), javaClass.kotlin, account)
        val page = api.getGroupFiles("456", "/folder", count = 10)
        api.deleteGroupFile(page.files.single())
        assertEquals("456", calls.last().second["group_id"])
        api.nextGroupFiles(page)
        assertEquals("456", calls.last().second["group_id"])
        assertEquals("/folder", calls.last().second["folder_id"])
        assertEquals(10, calls.last().second["start"])
    }

    @Test
    fun publicQueryMethodsDoNotReturnUntypedJsonOrMaps() {
        val prefix = "com.blr19c.falowp.bot.adapter.qqnative.adapter.expand."
        for (file in listOf(
            "QQNativeBaseApiExpandKt",
            "QQNativeGroupApiExpandKt",
            "QQNativePrivateApiExpandKt",
            "QQNativeGroupFileApiExpandKt",
            "QQNativeQzoneApiExpandKt"
        )) {
            for (method in Class.forName(prefix + file).declaredMethods) {
                if (!Modifier.isPublic(method.modifiers)) continue
                val function = method.kotlinFunction ?: continue
                val result = function.returnType.toString()
                assertFalse(
                    result.contains("JsonNode") || result.contains("Map<") || result == "kotlin.Any",
                    "${method.name}: $result"
                )
            }
        }
    }
}
