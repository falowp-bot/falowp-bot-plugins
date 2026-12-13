package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import io.github.kasukusakura.silkcodec.SilkCoder
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import kotlin.math.roundToInt

/**
 * QQ语音的SILK编解码与封装转换
 */
internal object SilkVoice {

    const val SAMPLE_RATE = 24000
    const val MAX_PLAYBACK_SECONDS = 600

    private const val BYTES_PER_SAMPLE = 2
    private const val PACKETS_PER_SECOND = 50
    private const val PCM_BYTES_PER_PACKET = SAMPLE_RATE * BYTES_PER_SAMPLE / PACKETS_PER_SECOND
    private const val MAX_PACKET_SIZE = 250
    private const val TENCENT_PREFIX = 0x02
    private const val END_MARKER = 0xFFFF
    private const val WAVE_HEADER_SIZE = 44
    private val SILK_HEADER = "#!SILK_V3".toByteArray()

    /**
     * 转换为腾讯SILK封装并返回语音秒数，非SILK文件返回null
     */
    fun copy(source: Path, target: Path, maxPackets: Int = Int.MAX_VALUE): Int? {
        Files.newInputStream(source).buffered().use { input ->
            input.mark(1)
            if (input.read() != TENCENT_PREFIX) input.reset()
            if (!input.readNBytes(SILK_HEADER.size).contentEquals(SILK_HEADER)) return null

            return Files.newOutputStream(target).buffered().use { output ->
                output.write(TENCENT_PREFIX)
                output.write(SILK_HEADER)
                copyPackets(input, output, maxPackets)
            }
        }
    }

    /**
     * 将SILK语音解码为浏览器可播放的单声道WAV
     */
    fun wave(source: Path, normalized: Path): ByteArray? {
        copy(source, normalized, MAX_PLAYBACK_SECONDS * PACKETS_PER_SECOND) ?: return null
        val pcm = ByteArrayOutputStream()
        Files.newInputStream(normalized).buffered().use { input ->
            SilkCoder.decode(input, pcm)
        }
        check(pcm.size() > 0 && pcm.size() % BYTES_PER_SAMPLE == 0) { "无效的PCM语音" }
        return waveFile(pcm.toByteArray())
    }

    /**
     * 编码单声道16位PCM临时文件并返回语音秒数
     */
    fun encode(pcm: Path, target: Path): Int {
        val bytes = Files.size(pcm)
        require(bytes > 0 && bytes % BYTES_PER_SAMPLE == 0L) { "无效的PCM语音" }

        //补齐最后一个20毫秒音频包，避免编码器丢弃尾音
        val remaining = (bytes % PCM_BYTES_PER_PACKET).toInt()
        if (remaining != 0) {
            Files.write(pcm, ByteArray(PCM_BYTES_PER_PACKET - remaining), APPEND)
        }
        Files.newInputStream(pcm).buffered().use { input ->
            Files.newOutputStream(target).buffered().use { output ->
                SilkCoder.encode(input, output, SAMPLE_RATE)
            }
        }
        return seconds(Files.size(pcm) / PCM_BYTES_PER_PACKET)
    }

    /**
     * 按小端序校验并复制数据包，去除标准SILK的可选结束标记
     */
    private fun copyPackets(input: InputStream, output: OutputStream, maxPackets: Int): Int {
        val payload = ByteArray(MAX_PACKET_SIZE)
        var packets = 0L
        while (true) {
            val low = input.read()
            if (low < 0) break
            val high = input.read()
            require(high >= 0) { "SILK包长度不完整" }
            val size = low or (high shl 8)
            if (size == END_MARKER) {
                require(input.read() == -1) { "SILK结束标记后存在多余数据" }
                break
            }

            require(packets < maxPackets) { "语音时长超限" }
            require(size in 1..MAX_PACKET_SIZE) { "无效的SILK包长度：$size" }
            require(input.readNBytes(payload, 0, size) == size) { "SILK数据包不完整" }
            output.write(low)
            output.write(high)
            output.write(payload, 0, size)
            packets++
        }
        require(packets > 0) { "SILK语音为空" }
        return seconds(packets)
    }

    /**
     * 按QQ语音消息要求将包数换算为整秒
     */
    private fun seconds(packets: Long): Int {
        return (packets.toDouble() / PACKETS_PER_SECOND).roundToInt().coerceAtLeast(1)
    }

    /**
     * 添加单声道PCM的WAV文件头
     */
    private fun waveFile(pcm: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(WAVE_HEADER_SIZE + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray())
        buffer.putInt(buffer.capacity() - 8)
        buffer.put("WAVEfmt ".toByteArray())
        buffer.putInt(16)
        buffer.putShort(1)
        buffer.putShort(1)
        buffer.putInt(SAMPLE_RATE)
        buffer.putInt(BYTES_PER_SAMPLE * SAMPLE_RATE)
        buffer.putShort(BYTES_PER_SAMPLE.toShort())
        buffer.putShort((BYTES_PER_SAMPLE * Byte.SIZE_BITS).toShort())
        buffer.put("data".toByteArray())
        buffer.putInt(pcm.size)
        buffer.put(pcm)
        return buffer.array()
    }
}
