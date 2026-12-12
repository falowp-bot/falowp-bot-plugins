package com.blr19c.falowp.bot.plugins.bili.api.model

/**
 * 页码从1开始,页大小仍由具体接口约束
 */
data class PageRequest(val number: Int = 1, val size: Int = 20) {
    init {
        require(number > 0) { "页码必须大于0" }
        require(size in 1..100) { "每页数量必须在1到100之间" }
    }
}

/**
 * 页码分页结果,总数未知时不伪造总页数
 */
data class PageResult<T>(val items: List<T>, val page: PageRequest, val total: Long?) {
    @Suppress("unused")
    val hasMore: Boolean? get() = total?.let { page.number.toLong() * page.size < it }
}
