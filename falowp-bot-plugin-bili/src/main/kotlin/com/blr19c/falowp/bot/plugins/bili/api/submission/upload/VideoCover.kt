@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * 只处理本地视频,不通过命令解释器传递文件名
 */
internal suspend fun extractFrame(file: Path, seconds: Double, executable: String): ByteArray =
    runInterruptible(Dispatchers.IO) {
        require(seconds.isFinite() && seconds >= 0 && Files.isRegularFile(file))
        val image = Files.createTempFile("bili-cover-", ".jpg")
        try {
            val process = ProcessBuilder(
                executable, "-nostdin", "-v", "error", "-y", "-ss", seconds.toString(),
                "-protocol_whitelist", "file", "-i", file.toAbsolutePath().toString(),
                "-frames:v", "1", "-vf", "scale=min(1920\\,iw):-2", "-q:v", "2", image.toString()
            ).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                check(process.waitFor(45, TimeUnit.SECONDS) && process.exitValue() == 0) { "视频截帧失败或超时" }
                check(Files.size(image) in 8..10 * 1024 * 1024) { "未截取到有效封面" }
                Files.readAllBytes(image)
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        } finally {
            Files.deleteIfExists(image)
        }
    }
