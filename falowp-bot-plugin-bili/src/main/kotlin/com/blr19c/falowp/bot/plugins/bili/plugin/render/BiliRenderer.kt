package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.readResource
import com.blr19c.falowp.bot.system.web.htmlToImageBase64
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 使用本地模板渲染卡片,失败时退回文字
 */
internal class BiliRenderer(private val imageEnabled: Boolean) : Log {
    suspend fun message(card: BiliCard): SendMessageChain {
        if (!imageEnabled) return SendMessage.builder(card.text()).build()
        return try {
            val template = readResource("plugins/bili/card.html") { it.bufferedReader().readText() }
            val image = htmlToImageBase64(html(card, template), "#card")
            SendMessage.builder().image(image).text(card.url).build()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("B站卡片生成失败,使用文字消息:{}", ex.javaClass.simpleName)
            SendMessage.builder(card.text()).build()
        }
    }

    /**
     * 外部文本全部通过DOM text写入,不拼接HTML
     */
    fun html(card: BiliCard, template: String): String {
        val page = Jsoup.parse(template)
        page.selectFirst("#label")!!.text(card.label)
        val author = card.author.ifBlank { "哔哩哔哩" }
        page.selectFirst("#author")!!.text(author)
        page.selectFirst("#avatar")!!.text(author.substring(0, author.offsetByCodePoints(0, 1)))
        page.selectFirst("#title")!!.text(card.title.take(160))
        page.selectFirst("#body")!!.text(card.body.take(1800))
        page.selectFirst("#url")!!.text(card.url)
        val time = DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm").withZone(ZoneId.of("Asia/Shanghai"))
        page.selectFirst("#time")!!.text(time.format(Instant.ofEpochSecond(card.timestamp)))
        val pictures = page.selectFirst("#pictures")!!
        for (url in card.pictures.take(3)) {
            val uri = runCatching { URI(url.replaceFirst(Regex("^//"), "https://")) }.getOrNull() ?: continue
            if (uri.scheme !in setOf("https", "http") || uri.userInfo != null || uri.port != -1) continue
            if (uri.host?.matches(Regex("i[0-9]+[.]hdslb[.]com")) != true) continue
            pictures.appendElement("img").attr("referrerpolicy", "no-referrer")
                .attr("src", "https://${uri.host}${uri.rawPath}").attr("alt", "")
        }
        val details = page.selectFirst("#details")!!
        card.details.take(8).forEach { details.appendElement("div").text(it.take(160)) }
        return page.outerHtml()
    }
}
