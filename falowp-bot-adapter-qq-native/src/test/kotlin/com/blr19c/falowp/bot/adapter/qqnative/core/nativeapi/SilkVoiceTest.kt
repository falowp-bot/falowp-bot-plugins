package com.blr19c.falowp.bot.adapter.qqnative.core.nativeapi

import com.blr19c.falowp.bot.adapter.qqnative.core.message.QQNativeOutgoingPart
import io.github.kasukusakura.silkcodec.SilkCoder
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import kotlin.test.*

class SilkVoiceTest {
    private val root = Files.createTempDirectory("silk-test-")
    private val source = root.resolve("input.media")
    private val target = root.resolve("voice.amr")
    private val header = "#!SILK_V3".toByteArray()
    private val tencent = byteArrayOf(2) + header
    private val packet = byteArrayOf(3, 0, 1, 2, 3)

    @AfterTest
    fun clean() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun passesThroughWithoutFfmpegAndUsesNativeMetadata() = runBlocking {
        val bytes = tencent + ByteArray(300 * packet.size) { packet[it % packet.size] }
        Files.write(source, bytes)
        val bridge = NativeBridge { _, args ->
            assertEquals("getRichMediaFilePathForGuild", args["method"])
            j(target.toString())
        }
        val element = NativeMedia(bridge, j(obj())).element(QQNativeOutgoingPart.Voice(source))
        val ptt = element.path("pttElement")
        assertEquals(4, element.i("elementType"))
        assertEquals(6, ptt.i("duration"))
        assertEquals(1, ptt.i("formatType"))
        assertEquals(1, ptt.i("voiceType"))
        assertEquals(digest("MD5", bytes).hex() + ".amr", ptt.s("fileName"))
        assertEquals(bytes.size.toString(), ptt.s("fileSize"))
        assertContentEquals(bytes, Files.readAllBytes(target))
    }

    @Test
    fun normalizesStandardSilkWithOrWithoutEndMarker() {
        for (end in listOf(byteArrayOf(), byteArrayOf(-1, -1))) {
            Files.write(source, header + packet + end)
            assertEquals(1, SilkVoice.copy(source, target))
            assertContentEquals(tencent + packet, Files.readAllBytes(target))
        }
    }

    @Test
    fun leavesOtherAudioForFfmpeg() {
        for (prefix in listOf("RIFF", "ID3", "#!AMR\n")) {
            Files.writeString(source, prefix)
            assertNull(SilkVoice.copy(source, target))
            assertFalse(Files.exists(target))
        }
    }

    @Test
    fun rejectsInvalidFraming() {
        val bad = listOf(
            byteArrayOf(), byteArrayOf(1), byteArrayOf(0, 0), byteArrayOf(1, 1) + ByteArray(257),
            byteArrayOf(2, 0, 1), packet + byteArrayOf(-1, -1, 0)
        )
        for (body in bad) {
            Files.write(source, tencent + body)
            assertFailsWith<IllegalArgumentException> { SilkVoice.copy(source, target) }
        }
    }

    @Test
    fun encodesPcmIncludingPartialLastFrame() {
        val samples = SilkVoice.SAMPLE_RATE * 2
        Files.write(source, ByteArray(samples * 2 - 2) { (it % 97).toByte() })
        assertEquals(2, SilkVoice.encode(source, target))
        val normalized = root.resolve("copy.silk")
        assertEquals(2, SilkVoice.copy(target, normalized))
        assertEquals(-1L, Files.mismatch(target, normalized))
        val pcm = ByteArrayOutputStream()
        Files.newInputStream(target).use { SilkCoder.decode(it, pcm) }
        assertEquals(samples * 2, pcm.size())
        assertTrue(pcm.toByteArray().any { it != 0.toByte() })
    }
}
