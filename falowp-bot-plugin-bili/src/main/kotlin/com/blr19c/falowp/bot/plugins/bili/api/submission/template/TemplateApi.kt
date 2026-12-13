@file:Suppress("UNUSED")

package com.blr19c.falowp.bot.plugins.bili.api.submission.template

import com.blr19c.falowp.bot.plugins.bili.api.client.*
import com.blr19c.falowp.bot.plugins.bili.api.submission.*

/**
 * 创作中心投稿模板
 */
class TemplateApi internal constructor(private val request: BiliRequestExecutor) {
    /**
     * 查询当前账号的投稿模板
     */
    suspend fun list(): List<SubmissionTemplate> {
        val data = request.read("/x/vupre/web/tpls", authenticated = true, service = BiliService.MEMBER)
        return if (data.isNull) emptyList() else decodeResponse(data)
    }

    /**
     * 新增模板,平台不返回编号,可通过list查询
     */
    suspend fun create(template: SubmissionTemplate) = save("add", template)

    suspend fun update(template: SubmissionTemplate) {
        require(template.id > 0)
        save("update", template)
    }

    suspend fun delete(id: Long) {
        require(id > 0)
        request.write("/x/vupre/web/tpl/delete", parameters("tid" to id), BiliService.MEMBER)
    }

    private suspend fun save(action: String, template: SubmissionTemplate) {
        (val id, val name, val title, val copyright, val isDefault, val tags, val categoryId, val description) = template
        require(name.isNotBlank() && copyright in 1..2 && isDefault in 0..1 && categoryId >= 0)
        val fields = parameters(
            "tid" to if (action == "add") 0 else id, "name" to name, "title" to title, "keywords" to tags,
            "description" to description, "typeid" to categoryId,
            "arctype" to if (copyright == 1) "Original" else "Copy", "is_default" to isDefault
        )
        request.write("/x/vupre/web/tpl/$action", fields, BiliService.MEMBER)
    }
}
