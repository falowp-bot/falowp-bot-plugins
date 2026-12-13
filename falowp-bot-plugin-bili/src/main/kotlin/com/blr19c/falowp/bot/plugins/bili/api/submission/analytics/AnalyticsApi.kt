@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.analytics

import com.blr19c.falowp.bot.plugins.bili.api.client.*

/**
 * 创作中心视频数据,仅查询当前登录账号
 */
class AnalyticsApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 查询视频和粉丝总量及增量
     */
    suspend fun overview(): CreatorOverview = decodeResponse(read("/index/stat"))

    /**
     * 对比最近发布的稿件,比例字段保留平台原始值
     */
    suspend fun compare(size: Int = 5): List<VideoPerformance> {
        require(size > 0)
        val data = read("/data/archive_diagnose/compare", parameters("size" to size)).path("list")
        return if (data.isNull) emptyList() else decodeResponse(data)
    }

    /**
     * 查询每日增量,保留服务端日期顺序
     */
    suspend fun trend(metric: VideoMetric = VideoMetric.PLAY): List<DailyGrowth> =
        decodeResponse(read("/data/pandect", parameters("type" to metric.code)))

    /**
     * 按日期返回各稿件的增量与分区排名,日期格式为yyyyMMdd
     */
    suspend fun survey(metric: VideoMetric = VideoMetric.PLAY): Map<String, VideoSurvey> =
        decodeResponse(read("/data/survey", parameters("type" to metric.code)))

    /**
     * 查询播放页面来源及设备分布
     */
    suspend fun sources(): PlaybackSources = decodeResponse(read("/data/playsource"))

    /**
     * 查询粉丝与非粉丝的地域和播放分布
     */
    suspend fun audience(): AudienceDistribution = decodeResponse(read("/data/base"))

    private suspend fun read(path: String, params: Map<String, String> = emptyMap()) =
        request.read("/x/web$path", params, authenticated = true, service = BiliService.MEMBER)
}
