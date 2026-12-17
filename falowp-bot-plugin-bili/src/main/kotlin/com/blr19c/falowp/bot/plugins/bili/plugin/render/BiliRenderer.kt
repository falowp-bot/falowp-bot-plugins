package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoAiSummary
import com.blr19c.falowp.bot.plugins.bili.api.video.BiliVideoInfo
import com.blr19c.falowp.bot.plugins.bili.api.video.SummaryState
import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.config
import com.blr19c.falowp.bot.system.resource.toMediaResource
import kotlinx.coroutines.*
import java.awt.image.BufferedImage

/**
 * 使用本地画布绘制推送卡片，发送时读取对应的随图文案
 */
internal class BiliRenderer(
    private val imageEnabled: Boolean,
    private val picture: suspend (String) -> ByteArray
) : Log {
    private val placeholder = Regex("\\{(\\w+)}")

    /**
     * 直接读取配置节点，保留用户显式设置的空字符串
     */
    private fun template(key: String): String = config("bot.plugin.bili.captions.$key").toJsonNode().asString("")

    /**
     * 登录地址仅用于生成二维码，不参与文案替换
     */
    suspend fun login(url: String): SendMessageChain {
        val image = withContext(Dispatchers.Default) {
            BiliCardFrame.login(url).toMediaResource()
        }
        val caption = template("login")
        return SendMessage {
            if (caption.isNotBlank()) text(caption)
            image(image)
        }
    }

    /**
     * 有摘要时发送卡片，其他状态只发送对应提示，留空时不回复
     */
    suspend fun summary(video: BiliVideoInfo, summary: BiliVideoAiSummary): SendMessageChain? {
        val card = BiliCards.summary(video, summary)
        val key = when (summary.state) {
            SummaryState.AVAILABLE -> return message(card)
            SummaryState.PENDING -> "summaryPending"
            SummaryState.NO_SPEECH -> "summaryNoSpeech"
            SummaryState.UNAVAILABLE -> "summaryUnavailable"
        }
        val caption = card.caption(key)
        return if (caption.isBlank()) null else SendMessage { text(caption) }
    }

    /**
     * 只替换模板中的占位符，正文中的同名片段按原文保留
     * 部分视频只有章节，使用带时间点的章节列表代替摘要正文
     */
    private fun BiliCard.caption(key: String = label.captionKey): String {
        return placeholder.replace(template(key)) {
            when (it.groupValues[1]) {
                "author" -> author
                "title" -> title
                "url" -> url
                "summary" -> if (key == BiliCardLabel.SUMMARY.captionKey) {
                    body.ifBlank { chapterText() }
                } else it.value
                else -> it.value
            }
        }
    }

    suspend fun message(card: BiliCard): SendMessageChain {
        if (!imageEnabled) return SendMessage { text(card.text()) }
        return try {
            val image = withContext(Dispatchers.Default) { render(card).toMediaResource() }
            val caption = card.caption()
            SendMessage {
                image(image)
                if (caption.isNotBlank()) text(caption)
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("B站卡片生成失败，使用文字消息", ex)
            SendMessage { text(card.text()) }
        }
    }

    /**
     * 直播只需要一张主图，优先使用头像。动态与视频的配图和头像可以同时加载
     */
    private suspend fun render(card: BiliCard): ByteArray = when (card.label) {
        BiliCardLabel.LIVE_START, BiliCardLabel.LIVE_END -> {
            val portrait = load(card.avatar, BiliLiveCard.AVATAR)
                ?: card.pictures.firstOrNull()?.let { load(it, BiliLiveCard.AVATAR) }
            BiliLiveCard(card, portrait).render()
        }
        BiliCardLabel.SUMMARY -> canvas(card, 1).summary()
        BiliCardLabel.DYNAMIC -> canvas(card, 3).dynamic()
    }

    private suspend fun canvas(card: BiliCard, limit: Int): BiliCardCanvas = coroutineScope {
        val avatar = async { load(card.avatar, BiliCardFrame.AVATAR) }
        val pictures = card.pictures.filter { it.isNotBlank() }.distinct().take(limit)
            .map { async { load(it, BiliCardFrame.CONTENT) } }.awaitAll().filterNotNull()
        BiliCardCanvas(card, pictures, avatar.await())
    }

    /**
     * 只缩小超出展示范围的原图，保留小图的实际尺寸供卡片选择布局
     */
    private suspend fun load(address: String, limit: Int): BufferedImage? {
        if (address.isBlank()) return null
        return try {
            val edit = ImageUtils.edit(picture(address))
            val [width, height] = edit.info()
            if (maxOf(width, height) > limit) edit.fit(limit, limit)
            edit.toBufferedImage()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().debug("B站卡片配图不可用:{}", ex.javaClass.simpleName)
            null
        }
    }
}
