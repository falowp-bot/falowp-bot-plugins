package com.blr19c.falowp.bot.plugins.bili.api.video

import com.blr19c.falowp.bot.plugins.bili.api.client.BiliApiException
import com.blr19c.falowp.bot.plugins.bili.api.client.BiliErrorKind
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException

/**
 * 当前弹幕池的时间分布,仅保留有弹幕的区间,相同峰值取最早出现的区间
 */
data class DanmakuTrend(val cid: String, val intervalSeconds: Int, val points: List<DanmakuPoint>) {
    @Suppress("unused")
    val peak: DanmakuPoint? get() = points.maxByOrNull { it.count }
}

/**
 * 从startSeconds开始的一个采样区间
 */
data class DanmakuPoint(val startSeconds: Int, val count: Int)

/**
 * 只读取弹幕时间戳,不保留正文和发送人信息
 */
internal fun parseDanmakuTrend(xml: String, cid: String, interval: Int): DanmakuTrend {
    val counts = sortedMapOf<Int, Int>()
    readDanmaku(xml) { raw, _ ->
        val time = raw.substringBefore(',').toDoubleOrNull() ?: return@readDanmaku
        if (!time.isFinite() || time < 0) return@readDanmaku
        val start = time.toInt() / interval * interval
        counts[start] = counts.getOrDefault(start, 0) + 1
    }
    return DanmakuTrend(cid, interval, counts.map { [start, count] -> DanmakuPoint(start, count) })
}

internal fun readDanmaku(xml: String, accept: (String, String) -> Unit) {
    val factory = XMLInputFactory.newFactory().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }
    try {
        val reader = factory.createXMLStreamReader(xml.reader())
        try {
            reader.nextTag()
            if (reader.localName != "i") throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT || reader.localName != "d") continue
                val raw = reader.getAttributeValue(null, "p") ?: continue
                accept(raw, reader.elementText)
            }
        } finally {
            reader.close()
        }
    } catch (_: XMLStreamException) {
        throw BiliApiException(BiliErrorKind.INVALID_RESPONSE)
    }
}
