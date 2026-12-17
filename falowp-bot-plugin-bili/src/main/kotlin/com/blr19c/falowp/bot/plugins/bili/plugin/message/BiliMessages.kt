package com.blr19c.falowp.bot.plugins.bili.plugin.message

import com.blr19c.falowp.bot.plugins.bili.api.auth.LoginState
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliErrorKind
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliRuntime
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.target
import com.blr19c.falowp.bot.system.TextTemplates
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.plugin.PluginRegister
import com.blr19c.falowp.bot.system.plugin.message.*
import kotlinx.coroutines.*

private val messages = TextTemplates("bot.plugin.bili.messages")

private suspend fun BotApi.reply(key: String, vararg variables: Pair<String, Any?>) {
    sendReplyIfNotBlank(messages(key, *variables))
}

/**
 * 登录、订阅管理及视频摘要的消息交互
 */
internal fun biliMessages(service: BiliRuntime): List<PluginRegister> = listOf(
    message(Regex("^[bB]站订阅\\s*(\\d+)(?:\\s+(动态|直播|全部))?$"), auth = ApiAuth.MANAGER) { args ->
        handle {
            val type = args.getOrElse(1) { "" }
            val dynamic = type != "直播" && service.config.dynamicEnabled
            val live = type != "动态" && service.config.liveEnabled
            if (!dynamic && !live) return@handle reply("disabled")
            val name = service.subscriptions.add(args[0], target(), dynamic, live)
            reply("subscribed", "name" to name, "uid" to args[0], "type" to label(dynamic, live))
        }
    },
    message(Regex("^删除[bB]站订阅\\s*(\\d+)$"), auth = ApiAuth.MANAGER) { [uid] ->
        handle {
            val removed = service.subscriptions.remove(uid, target())
            reply(if (removed) "unsubscribed" else "notSubscribed", "uid" to uid)
        }
    },
    message(Regex("^查看[bB]站订阅$")) {
        handle {
            val selected = target()
            val entries = service.store.authors().mapNotNull { (val uid, val name, val subscriptions) ->
                (val dynamic, val live) = subscriptions.find { it.target == selected } ?: return@mapNotNull null
                messages("entry", "name" to name, "uid" to uid, "type" to label(dynamic, live))
            }
            when {
                entries.isNotEmpty() -> reply(
                    "subscriptions", "count" to entries.size, "entries" to entries.joinToString("\n")
                )
                service.config.subscriptionsEnabled -> reply("emptyHint")
                else -> reply("empty")
            }
        }
    },
    message(Regex("^[bB]站登录$"), auth = ApiAuth.ADMINISTRATOR) {
        if (receiveMessage.source.type != SourceTypeEnum.PRIVATE) return@message reply("privateLogin")
        if (!service.loginMutex.tryLock()) return@message reply("loginBusy")
        try {
            handle {
                val qr = service.client.auth.createQrCode()
                sendReply(service.renderer.login(qr.url))
                val state = service.client.auth.awaitLogin(qr.key)
                if (state == LoginState.SUCCESS) {
                    service.client.auth.ensureDevice()
                    reply("loginSuccess")
                } else reply("loginExpired")
            }
        } finally {
            service.loginMutex.unlock()
        }
    },
    message(Regex("^[bB]站状态$"), auth = ApiAuth.ADMINISTRATOR) {
        handle {
            val [loggedIn, uid, name] = service.client.auth.status()
            val subscriptions = service.store.authors().sumOf { it.subscriptions.size }
            val account = if (loggedIn) messages("account", "name" to name, "uid" to uid) else messages("loggedOut")
            reply(
                "status", "account" to account, "subscriptions" to subscriptions,
                "pending" to service.store.count(false), "failed" to service.store.count(true)
            )
        }
    }
) + if (service.config.summaryEnabled) listOf(summary(service)) else emptyList()

private fun label(dynamic: Boolean, live: Boolean): String = when {
    dynamic && live -> messages("all")
    dynamic -> messages("dynamic")
    else -> messages("live")
}

/**
 * 视频分享摘要
 */
private fun summary(service: BiliRuntime): PluginRegister {
    val match = MessageMatch(messageType = MessageTypeEnum.SHARE, customBlock = { receive ->
        receive.content.share.any { it.appName == "哔哩哔哩" }
    })
    return message(match, terminateEvent = false) {
        handle {
            val ids = receiveMessage.content.share.filter { it.appName == "哔哩哔哩" }.take(3)
                .mapNotNull { service.client.video.resolveBvid(it.sourceUrl) }.distinct()
            for (id in ids) {
                val video = service.client.video.detail(id)
                val summary = service.client.video.summary(video)
                service.renderer.summary(video, summary)?.let { sendReply(it) }
            }
        }
    }
}

/**
 * 统一交互失败提示,不回显接口凭证或原始异常
 */
private suspend fun BotApi.handle(block: suspend BotApi.() -> Unit) {
    try {
        block()
    } catch (ex: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        reply("timeout")
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: BiliApiException) {
        log().warn("B站请求未完成 类型:{} 业务码:{} HTTP状态:{}", ex.kind, ex.code, ex.status)
        val key = when (ex.kind) {
            BiliErrorKind.AUTHENTICATION -> "authentication"
            BiliErrorKind.RISK_CONTROL -> "riskControl"
            BiliErrorKind.RATE_LIMIT -> "rateLimit"
            else -> "unavailable"
        }
        reply(key)
    } catch (ex: Exception) {
        log().warn("B站消息处理失败:{}", ex.javaClass.simpleName)
        reply("failed")
    }
}
