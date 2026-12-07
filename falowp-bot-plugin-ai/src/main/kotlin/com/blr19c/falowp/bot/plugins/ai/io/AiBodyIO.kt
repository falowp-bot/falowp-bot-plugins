package com.blr19c.falowp.bot.plugins.ai.io

import io.ktor.utils.io.*
import java.io.ByteArrayOutputStream

internal suspend fun ByteReadChannel.readBoundedText(limit: Int): String {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = readAvailable(buffer, 0, buffer.size)
        if (count < 0) break
        require(bytes.size() + count <= limit) { "数据过大" }
        bytes.write(buffer, 0, count)
    }
    return bytes.toString(Charsets.UTF_8)
}
