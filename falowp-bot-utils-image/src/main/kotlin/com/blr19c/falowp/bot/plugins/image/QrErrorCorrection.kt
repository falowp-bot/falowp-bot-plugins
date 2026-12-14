package com.blr19c.falowp.bot.plugins.image

/**
 * 二维码纠错等级，从低到高依次为L、M、Q、H
 * 纠错等级越高，可容纳的内容越少，带中心标识时建议使用H
 */
enum class QrErrorCorrection { L, M, Q, H }
