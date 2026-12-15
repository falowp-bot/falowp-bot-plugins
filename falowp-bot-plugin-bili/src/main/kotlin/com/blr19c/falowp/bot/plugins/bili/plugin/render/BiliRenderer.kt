package com.blr19c.falowp.bot.plugins.bili.plugin.render

import com.blr19c.falowp.bot.plugins.image.ImageUtils
import com.blr19c.falowp.bot.system.Log
import com.blr19c.falowp.bot.system.api.SendMessage
import com.blr19c.falowp.bot.system.api.SendMessageChain
import com.blr19c.falowp.bot.system.resource.toMediaResource
import kotlinx.coroutines.*
import java.awt.image.BufferedImage

/**
 * 使用本地画布绘制推送卡片，图片消息后保留可点击的原始链接
 */
internal class BiliRenderer(
    private val imageEnabled: Boolean,
    private val picture: suspend (String) -> ByteArray
) : Log {
    suspend fun message(card: BiliCard): SendMessageChain {
        if (!imageEnabled) return SendMessage { text(card.text()) }
        return try {
            val image = withContext(Dispatchers.Default) {
                val pictures = card.pictures.filter { it.isNotBlank() }.distinct().take(3)
                    .map { async { load(it) } }.awaitAll().filterNotNull()
                BiliCardCanvas(card, pictures).render().toMediaResource()
            }
            SendMessage {
                image(image)
                text(card.url)
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().warn("B站卡片生成失败，使用文字消息", ex)
            SendMessage { text(card.text()) }
        }
    }

    /**
     * 单张配图不可用时仍展示其他图片及正文
     */
    private suspend fun load(address: String): BufferedImage? {
        return try {
            ImageUtils.edit(picture(address)).fit(760, 760).toBufferedImage()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            log().debug("B站卡片配图不可用:{}", ex.javaClass.simpleName)
            null
        }
    }
}
