@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.upload

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * 暂停后等待在途分片写入断点,恢复后继续取片,取消任务直接取消调用协程
 */
class UploadControl {
    private val paused = MutableStateFlow(false)

    fun pause() {
        paused.value = true
    }

    fun resume() {
        paused.value = false
    }

    internal suspend fun awaitResume() {
        if (paused.value) paused.first { !it }
    }
}
