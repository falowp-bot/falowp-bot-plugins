package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeQzoneCommentPage
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeQzoneFeed
import com.blr19c.falowp.bot.adapter.qqnative.adapter.expand.model.QQNativeQzoneFeedPage
import com.blr19c.falowp.bot.system.json.Json
import kotlinx.coroutines.runBlocking
import tools.jackson.databind.JsonNode
import kotlin.test.*

class QzoneTest {
    private val feed = j(
        obj(
            "cell_common" to obj(
                "union_id" to obj(
                    "ugc_id" to "post",
                    "ext_ids" to listOf(obj("unsigned_numeric" to "18446744073709551615"))
                ),
                "app_id" to 311, "cur_like_key" to "like", "domain_type" to 1, "time" to "1700000000"
            ),
            "cell_user_info" to obj("user" to obj("uin" to "123")),
            "cell_summary" to obj("summary" to listOf(obj("type" to 0, "content" to "你好"))),
            "cell_feed_transfer" to obj("opaque" to "keep"),
            "cell_comment" to obj("comments" to listOf(obj("id" to "comment", "user" to obj("uin" to "456"))))
        )
    )
    private val reference get() = NativeQzoneProtocol.feed(feed, "123").reference!!

    private class Fixture {
        var clock = 1000L
        val calls = mutableListOf<Pair<QzoneRoute, JsonNode>>()
        var response: (QzoneRoute, JsonNode) -> JsonNode = { _, _ -> j(obj()) }
        val service = NativeQzone(j(obj("id" to "123", "uid" to "u_123")), { "u_$it" }, { route, body ->
            calls.add(route to body)
            response(route, body)
        }, { clock })

        suspend fun call(operation: String, vararg parameters: Pair<String, Any?>) =
            service.call(operation, j(obj(*parameters)))
    }

    @Test
    fun preservesRawIdentityAndConvertsPublicModels() {
        val model = Json.convertValue<QQNativeQzoneFeed>(j(NativeQzoneProtocol.feed(feed, "123")))
        assertEquals("你好", model.content)
        assertEquals(1700000000, model.time)
        assertEquals(
            "18446744073709551615",
            NativeQzoneProtocol.wire(model.reference!!).path("union_id").path("ext_ids")[0].s("unsigned_numeric")
        )
        assertEquals("keep", NativeQzoneProtocol.wire(model.reference).path("cell_feed_transfer").s("opaque"))
        assertEquals("123", model.user!!.id)
        assertNull(NativeQzoneProtocol.feed(j(obj("unknown" to true))).reference)
    }

    @Test
    fun rejectsBusinessErrorsAndMissingSuccessWithoutLeakingResponse() {
        for (value in listOf(
            j(obj("retcode" to -3000, "message" to "p_skey=secret")),
            j(obj()),
            j(obj("retcode" to 0))
        )) {
            val failure = assertFailsWith<IllegalStateException> { NativeQzoneProtocol.response(value) }
            assertFalse(failure.message.orEmpty().contains("secret"))
        }
        assertEquals(j(obj()), NativeQzoneProtocol.response(j(obj("retcode" to 0, "data" to obj()))))
    }

    @Test
    fun friendPaginationPreservesAnchorAndRejectsForeignOrExpiredCursor(): Unit = runBlocking {
        val f = Fixture()
        f.response =
            { _, _ -> j(obj("feeds" to listOf(obj("feed" to feed)), "has_more" to true, "attach_info" to "page2")) }
        val first = Json.convertValue<QQNativeQzoneFeedPage>(f.call("qzone_friends"))
        f.response = { _, _ -> j(obj("feeds" to emptyList<Any>(), "has_more" to false)) }
        val last = Json.convertValue<QQNativeQzoneFeedPage>(f.call("qzone_friends", "cursor" to first.nextCursor))
        assertNull(last.nextCursor)
        assertEquals("page2", f.calls.last().second.s("attach_info"))
        assertEquals(
            NativeQzoneProtocol.wire(reference).path("union_id"),
            f.calls.last().second.path("last_client_feed_union_id")
        )
        assertEquals(f.calls.first().second.s("refresh_id"), f.calls.last().second.s("refresh_id"))
        assertFailsWith<IllegalArgumentException> { f.call("qzone_posts", "cursor" to first.nextCursor) }
        assertFailsWith<IllegalArgumentException> { Fixture().call("qzone_friends", "cursor" to first.nextCursor) }
        f.clock += 600_000
        assertFailsWith<IllegalArgumentException> { f.call("qzone_friends", "cursor" to first.nextCursor) }
    }

    @Test
    fun rejectsStuckAndMalformedPages(): Unit = runBlocking {
        val f = Fixture()
        f.response =
            { _, _ -> j(obj("feeds" to listOf(obj("feed" to feed)), "has_more" to true, "attach_info" to "same")) }
        val first = f.call("qzone_posts", "userId" to "456")
        assertEquals("u_456", f.calls.first().second.s("host_uid"))
        assertFailsWith<IllegalStateException> {
            f.call(
                "qzone_posts",
                "userId" to "456",
                "cursor" to first.s("nextCursor")
            )
        }
        f.response = { _, _ -> j(obj("has_more" to false)) }
        assertFailsWith<IllegalStateException> { f.call("qzone_friends") }
    }

    @Test
    fun publishValidatesAudienceBeforeSendingAndKeepsText(): Unit = runBlocking {
        val f = Fixture()
        f.response = { _, _ -> j(obj("feed" to feed)) }
        assertFailsWith<IllegalArgumentException> { f.call("qzone_publish", "content" to "hello", "visibility" to 3) }
        assertFailsWith<IllegalArgumentException> { f.call("qzone_publish", "content" to " ", "visibility" to 1) }
        assertTrue(f.calls.isEmpty())
        f.call("qzone_publish", "content" to "正文\n第二行", "visibility" to 3, "userIds" to listOf("456"))
        val sent = f.calls.single().second.path("feed")
        assertEquals("456", sent.path("cell_permission").path("right").path("white_uins")[0].asString())
        assertEquals("正文\n第二行", sent.path("cell_summary").path("summary")[0].s("content"))
        assertEquals(QzoneRoute.PUBLISH, f.calls.single().first)
    }

    @Test
    fun unlikeUsesSeparateRouteAndDoesNotRetryMissingAcknowledgement(): Unit = runBlocking {
        val f = Fixture()
        assertFailsWith<IllegalStateException> { f.call("qzone_like", "reference" to reference, "enabled" to false) }
        assertEquals(1, f.calls.size)
        assertEquals(QzoneRoute.UNLIKE, f.calls.single().first)
        assertEquals(
            NativeQzoneProtocol.wire(reference).path("cell_feed_transfer"),
            f.calls.single().second.path("cell_feed_transfer")
        )
        assertFailsWith<IllegalArgumentException> {
            f.call(
                "qzone_like",
                "reference" to reference.copy(context = NativeQzoneProtocol.encode(j(obj("union_id" to obj("ugc_id" to "post"))))),
                "enabled" to true
            )
        }
        assertEquals(1, f.calls.size)
    }

    @Test
    fun commentPaginationUsesDetailThenContinuationAndPreservesReference(): Unit = runBlocking {
        val f = Fixture()
        f.response = { route, _ ->
            if (route == QzoneRoute.DETAIL) j(
                obj(
                    "feed" to obj("feed" to feed),
                    "has_more" to true,
                    "attach_info" to "comments2"
                )
            )
            else j(obj("cell_comment" to obj("comments" to listOf(obj("id" to "second"))), "has_more" to false))
        }
        val page = Json.convertValue<QQNativeQzoneCommentPage>(f.call("qzone_comments", "reference" to reference))
        assertEquals("comment", page.comments.single().id)
        val next = Json.convertValue<QQNativeQzoneCommentPage>(
            f.call(
                "qzone_comments",
                "reference" to page.reference,
                "cursor" to page.nextCursor
            )
        )
        assertEquals("second", next.comments.single().id)
        assertEquals(QzoneRoute.COMMENTS, f.calls.last().first)
        assertEquals("comments2", f.calls.last().second.s("attach_info"))
        assertNull(next.nextCursor)
    }

    @Test
    fun repliesKeepCompleteParentAndUseServerReplyCursor(): Unit = runBlocking {
        val f = Fixture()
        val parent = j(
            obj(
                "id" to "parent",
                "user" to obj("uin" to "456"),
                "reply_attach_info" to "initial",
                "opaque" to "keep"
            )
        )
        f.response = { route, _ ->
            if (route == QzoneRoute.REPLY) j(obj("reply" to obj("id" to "new")))
            else j(obj("replys" to listOf(obj("id" to "old")), "has_more" to false))
        }
        f.call(
            "qzone_reply",
            "reference" to reference,
            "comment" to NativeQzoneProtocol.comment(parent, reference),
            "content" to "回复"
        )
        assertEquals(parent, f.calls.last().second.path("comment"))
        assertEquals("456", f.calls.last().second.path("reply").path("target_user").s("uin"))
        f.call("qzone_replies", "reference" to reference, "comment" to NativeQzoneProtocol.comment(parent, reference))
        assertEquals("initial", f.calls.last().second.s("reply_attach_info"))
        assertEquals(parent, f.calls.last().second.path("cur_comment"))
    }

    @Test
    fun malformedRepliesAreNotReportedAsAnEmptyPage(): Unit = runBlocking {
        val f = Fixture()
        assertFailsWith<IllegalStateException> {
            f.call(
                "qzone_replies",
                "reference" to reference,
                "comment" to NativeQzoneProtocol.comment(j(obj("id" to "parent")), reference)
            )
        }
        f.response = { _, _ -> j(obj("feed" to obj("feed" to obj("cell_comment" to "invalid")))) }
        assertFailsWith<IllegalStateException> {
            f.call("qzone_comments", "reference" to reference)
        }
    }

}
