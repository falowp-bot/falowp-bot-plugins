@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api

import com.blr19c.falowp.bot.plugins.bili.api.auth.*
import com.blr19c.falowp.bot.plugins.bili.api.auth.database.DatabaseBiliSessionStore
import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.comment.CommentApi
import com.blr19c.falowp.bot.plugins.bili.api.dynamic.DynamicApi
import com.blr19c.falowp.bot.plugins.bili.api.live.LiveApi
import com.blr19c.falowp.bot.plugins.bili.api.search.SearchApi
import com.blr19c.falowp.bot.plugins.bili.api.user.UserApi
import com.blr19c.falowp.bot.plugins.bili.api.video.VideoApi
import io.ktor.client.engine.HttpClientEngine
import java.io.Closeable

/**
 * B站API入口,独立创建和关闭,不注册插件或启动后台任务
 * 默认通过db包持久化会话,自行创建的HTTP引擎由客户端关闭,传入的引擎由调用方管理
 */
class BiliClient(
    config: BiliConfig = BiliConfig(),
    sessionStore: BiliSessionStore = DatabaseBiliSessionStore(),
    engine: HttpClientEngine? = null
) : Closeable {
    private val cookies = BiliCookies(sessionStore)
    private val http = BiliHttp(config, cookies, engine)
    private val signer = WbiSigner(http)
    val auth = AuthApi(http, cookies, signer)
    private val executor = BiliRequestExecutor(http, cookies, signer, auth)
    val transport: BiliApiTransport = executor
    val user = UserApi(executor)
    val dynamic = DynamicApi(executor)
    val video = VideoApi(executor)
    val comment = CommentApi(executor)
    val search = SearchApi(executor)
    val live = LiveApi(executor, cookies)
    override fun close() = http.close()
}
