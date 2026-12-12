package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import io.github.kasukusakura.silkcodec.SilkCoder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import kotlin.math.roundToInt

/** QQ 语音使用腾讯 SILK V3，每个包对应 20 ms 单声道音频。 */
internal object SilkVoice {
    const val SAMPLE_RATE = 24000
    private const val PACKETS_PER_SECOND = 50
    private const val PCM_BYTES_PER_PACKET = SAMPLE_RATE * 2 / PACKETS_PER_SECOND
    private const val TENCENT = 0x02
    private val header = "#!SILK_V3".toByteArray()

    private fun seconds(packets: Long) = (packets.toDouble() / PACKETS_PER_SECOND).roundToInt().coerceAtLeast(1)

    /** 根据内容识别，非 SILK 返回 null。标准格式补充腾讯前缀并移除可选的结束标记。 */
    fun copy(source: Path, target: Path): Int? = Files.newInputStream(source).buffered().use { input ->
        input.mark(header.size + 1)
        if (input.read() != TENCENT) input.reset()
        if (!input.readNBytes(header.size).contentEquals(header)) return null

        var packets = 0L
        Files.newOutputStream(target).buffered().use { output ->
            output.write(TENCENT)
            output.write(header)
            val payload = ByteArray(250)
            while (true) {
                val low = input.read()
                if (low < 0) break
                val high = input.read()
                require(high >= 0) { "SILK 包长度不完整" }
                val size = low or (high shl 8)
                if (size == 0xffff) {
                    require(input.read() == -1) { "SILK 结束标记后存在多余数据" }
                    break
                }
                require(size in 1..payload.size) { "无效的 SILK 包长度：$size" }
                require(input.readNBytes(payload, 0, size) == size) { "SILK 数据包不完整" }
                output.write(low)
                output.write(high)
                output.write(payload, 0, size)
                packets++
            }
        }
        require(packets > 0) { "SILK 语音为空" }
        seconds(packets)
    }

    /** 输入是 FFmpeg 生成的临时 s16le 文件，补齐最后一帧以免编码器截掉尾音。 */
    fun encode(pcm: Path, target: Path): Int {
        val bytes = Files.size(pcm)
        require(bytes > 0 && bytes % 2 == 0L) { "无效的 PCM 语音" }
        val remaining = (bytes % PCM_BYTES_PER_PACKET).toInt()
        if (remaining != 0) Files.write(pcm, ByteArray(PCM_BYTES_PER_PACKET - remaining), APPEND)
        Files.newInputStream(pcm).buffered().use { input ->
            Files.newOutputStream(target).buffered().use { output ->
                SilkCoder.encode(input, output, SAMPLE_RATE)
            }
        }
        return seconds(Files.size(pcm) / PCM_BYTES_PER_PACKET)
    }
}
