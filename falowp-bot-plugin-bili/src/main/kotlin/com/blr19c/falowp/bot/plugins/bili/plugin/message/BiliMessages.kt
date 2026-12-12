package com.blr19c.falowp.bot.plugins.bili.plugin.message

import com.blr19c.falowp.bot.plugins.bili.api.auth.LoginState
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliErrorKind
import com.blr19c.falowp.bot.plugins.bili.api.video.SummaryState
import com.blr19c.falowp.bot.plugins.bili.plugin.BiliRuntime
import com.blr19c.falowp.bot.plugins.bili.plugin.render.BiliCards
import com.blr19c.falowp.bot.plugins.bili.plugin.subscription.SubscriptionTarget
import com.blr19c.falowp.bot.system.adapter.AdapterApplication
import com.blr19c.falowp.bot.system.api.*
import com.blr19c.falowp.bot.system.expand.encodeToBase64String
import com.blr19c.falowp.bot.system.plugin.PluginRegister
import com.blr19c.falowp.bot.system.plugin.message.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.client.j2se.MatrixToImageWriter
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

/**
 * 登录、订阅管理及视频摘要的消息交互
 */
internal fun biliMessages(service: BiliRuntime): List<PluginRegister> = listOf(
    message(Regex("^[bB]站订阅\\s*(\\d+)(?:\\s+(动态|直播|全部))?$"), auth = ApiAuth.MANAGER) { args ->
        handle {
            val type = args.getOrElse(1) { "" }
            val dynamic = type != "直播" && service.config.dynamicEnabled
            val live = type != "动态" && service.config.liveEnabled
            if (!dynamic && !live) return@handle sendReply("当前未开启此类推送")
            val name = service.subscriptions.add(args[0], target(), dynamic, live)
            sendReply("已订阅 $name · ${args[0]}\n接收内容：${label(dynamic, live)}\n首次订阅不补发历史消息")
        }
    },
    message(Regex("^删除[bB]站订阅\\s*(\\d+)$"), auth = ApiAuth.MANAGER) { [uid] ->
        handle {
            val removed = service.subscriptions.remove(uid, target())
            sendReply(if (removed) "已取消订阅 $uid" else "当前会话没有订阅这个UP")
        }
    },
    message(Regex("^查看[bB]站订阅$")) {
        handle {
            val selected = target()
            val entries = service.store.authors().mapNotNull { author ->
                val subscription = author.subscriptions.find { it.target == selected } ?: return@mapNotNull null
                "${author.name} · ${author.uid} · ${label(subscription.dynamic, subscription.live)}"
            }
            if (entries.isEmpty()) sendReply("当前没有B站订阅\n发送「B站订阅 UID」添加")
            else sendReply(entries.joinToString("\n", prefix = "当前B站订阅 · ${entries.size}\n"))
        }
    },
    message(Regex("^[bB]站登录$"), auth = ApiAuth.ADMINISTRATOR) {
        if (receiveMessage.source.type != SourceTypeEnum.PRIVATE) return@message sendReply("请私聊机器人发送「B站登录」完成扫码")
        if (!service.loginMutex.tryLock()) return@message sendReply("已有登录流程进行中,请完成或等待二维码过期")
        try {
            handle {
                val qr = service.client.auth.createQrCode()
                val image = withContext(Dispatchers.IO) {
                    val output = ByteArrayOutputStream()
                    MatrixToImageWriter.writeToStream(
                        QRCodeWriter().encode(qr.url, BarcodeFormat.QR_CODE, 320, 320),
                        "PNG",
                        output
                    )
                    output.toByteArray().encodeToBase64String()
                }
                sendReply(
                    SendMessage.builder().text("B站账号登录\n请使用哔哩哔哩APP扫码并确认,三分钟内有效").image(image)
                        .build()
                )
                val state = service.client.auth.awaitLogin(qr.key)
                if (state == LoginState.SUCCESS) {
                    service.client.auth.ensureDevice()
                    sendReply("B站登录成功,订阅任务将使用此账号访问接口")
                } else sendReply("二维码已过期,请重新发送「B站登录」")
            }
        } finally {
            service.loginMutex.unlock()
        }
    },
    message(Regex("^[bB]站状态$"), auth = ApiAuth.ADMINISTRATOR) {
        handle {
            val [loggedIn, uid, name] = service.client.auth.status()
            val subscriptions = service.store.authors().sumOf { it.subscriptions.size }
            val account = if (loggedIn) "$name · $uid" else "未登录"
            sendReply(
                """
                B站服务状态
                登录：$account
                订阅：$subscriptions
                待投递：${service.store.count(false)}
                失败待处理：${service.store.count(true)}
                """.trimIndent()
            )
        }
    },
    message(Regex("^重试[bB]站推送$"), auth = ApiAuth.MANAGER) {
        handle {
            val count = service.store.retry(target())
            sendReply("已安排重试 $count 条推送")
        }
    }
) + if (service.config.summaryEnabled) listOf(summary(service)) else emptyList()

private fun label(dynamic: Boolean, live: Boolean): String = when {
    dynamic && live -> "动态 / 直播"
    dynamic -> "动态"
    else -> "直播"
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
                val reason = when (summary.state) {
                    SummaryState.AVAILABLE -> {
                        sendReply(service.renderer.message(BiliCards.summary(video, summary)))
                        continue
                    }

                    SummaryState.PENDING -> "摘要正在生成，请稍后再试"
                    SummaryState.NO_SPEECH -> "没有识别到可以总结的语音"
                    SummaryState.UNAVAILABLE -> "这个视频暂时无法生成摘要"
                }
                sendReply("${video.title}\n$reason\nhttps://www.bilibili.com/video/$id")
            }
        }
    }
}

/**
 * 从当前会话定位唯一机器人账号,不猜测跨适配器目标
 */
private fun BotApi.target(): SubscriptionTarget {
    (val source, val self, val adapter) = receiveMessage
    val candidates = AdapterApplication.botInfos().filter {
        it["botId"] == self.id && adapter.id in setOf(it["adapterId"], it["messageAdapterId"])
    }
    require(candidates.size == 1) { "无法确定机器人账号" }
    return SubscriptionTarget(
        candidates.single().getValue("adapterId"),
        self.id,
        source.id,
        source.type
    )
}

/**
 * 统一交互失败提示,不回显接口凭证或原始异常
 */
private suspend fun BotApi.handle(block: suspend BotApi.() -> Unit) {
    try {
        block()
    } catch (ex: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        sendReply("本次操作已超时,请稍后重试")
    } catch (ex: CancellationException) {
        throw ex
    } catch (ex: BiliApiException) {
        sendReply(
            "B站请求未完成：${
                when (ex.kind) {
                    BiliErrorKind.AUTHENTICATION -> "请管理员重新登录"
                    BiliErrorKind.RISK_CONTROL -> "触发平台校验,请稍后再试"
                    BiliErrorKind.RATE_LIMIT -> "请求过于频繁,请稍后再试"
                    else -> "接口暂不可用,请稍后重试"
                }
            }"
        )
    } catch (ex: Exception) {
        log().warn("B站消息处理失败:{}", ex.javaClass.simpleName)
        sendReply("本次操作未完成,请检查UID、机器人目标或服务状态")
    }
}
