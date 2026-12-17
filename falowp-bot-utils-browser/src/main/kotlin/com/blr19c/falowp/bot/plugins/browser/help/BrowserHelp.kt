package com.blr19c.falowp.bot.plugins.browser.help

import com.blr19c.falowp.bot.plugins.browser.BrowserLogo
import com.blr19c.falowp.bot.plugins.browser.BrowserUtils
import com.blr19c.falowp.bot.system.botDisplayName
import com.blr19c.falowp.bot.system.plugin.help.*
import com.blr19c.falowp.bot.system.readResource
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * HTML 帮助卡片，普通内容由 DOM 转义，只有明确声明的 HTML 片段会解析为标签
 */
internal object BrowserHelp {
    suspend fun render(page: HelpPage): ByteArray {
        val template = readResource("plugins/browser/help.html").decodeToString()
        val document = Jsoup.parse(template)
        document.outputSettings().prettyPrint(false)
        val header = document.selectFirst("header")!!
        val content = document.selectFirst("#content")!!
        when (page) {
            is HelpPage.Menu -> {
                header.heading(page.title)
                content.menu(page)
            }
            is HelpPage.Detail -> {
                val accent = page.content.accent.toString(16).padStart(6, '0')
                document.body().attr("style", "--accent:#$accent")
                header.heading(page.title, page.content.hero)
                if (page.content.blocks.isNotEmpty()) {
                    content.appendElement("section").attr("id", "pluginDesc").blocks(page.content.blocks)
                }
            }
        }
        return BrowserUtils.render(document.outerHtml(), ".card-container") {
            if (page is HelpPage.Detail) classpathDirectory(page.item.resourceDirectory)
        }
    }

    private fun Element.heading(title: String, hero: HelpHero? = null) {
        val heading = appendElement("div")
        if (hero == null) {
            heading.addClass("heading")
            heading.appendElement("img").attr("src", BrowserLogo.falowpBot.dataUri).attr("alt", "")
            heading.appendElement("h1").attr("id", "pluginName").text(title)
            val brand = botDisplayName()
            if (brand.isNotBlank()) appendElement("span").addClass("brand").text(brand)
            return
        }
        addClass("hero")
        if (hero.label.isNotBlank()) heading.appendElement("b").text(hero.label)
        heading.appendElement("h1").attr("id", "pluginName").text(hero.title)
        if (hero.subtitle.isNotBlank()) heading.appendElement("p").text(hero.subtitle)
        hero.image?.let { appendElement("img").attr("src", it).attr("alt", "") }
    }

    private fun Element.menu(page: HelpPage.Menu) {
        if (page.groups.isEmpty()) {
            appendElement("section").text("暂无可展示的功能")
            return
        }
        addClass("menu")
        for ([tag, items] in page.groups) {
            val section = appendElement("section")
            section.appendElement("h2").text(tag)
            val list = section.appendElement("ul")
            for (item in items) {
                val entry = list.appendElement("li").text(item.name)
                if (!item.enabled) entry.addClass("disabled")
            }
        }
    }

    /**
     * 递归排版分组与卡片，保留原始声明顺序
     */
    private fun Element.blocks(blocks: List<HelpBlock>) {
        addClass("help-blocks")
        for (block in blocks) {
            when (block) {
                is HelpBlock.Text -> appendElement("p").addClass("help-text")
                    .addClass("help-${block.style.name.lowercase()}")
                    .attr("style", "text-align:${block.align.name.lowercase()}").text(block.value)
                is HelpBlock.Section -> {
                    val section = appendElement("div").addClass("help-group")
                    section.appendElement("h2").text(block.title)
                    section.blocks(block.blocks)
                }
                is HelpBlock.Item -> {
                    val row = appendElement("div").addClass("help-item")
                    row.appendElement("strong").text(block.name)
                    row.appendElement("span").text(block.description)
                }
                is HelpBlock.Image -> {
                    val image = appendElement("img").attr("src", block.path).attr("alt", block.alt)
                    image.attr("style", "justify-self:${block.align.name.lowercase()}")
                    block.width?.let { image.attr("width", it.toString()) }
                }
                is HelpBlock.Note -> appendElement("aside").addClass("help-note").tone(block.tone).text(block.value)
                is HelpBlock.Code -> appendElement("pre").addClass("help-code").text(block.value)
                is HelpBlock.Badges -> {
                    val badges = appendElement("div").addClass("help-badges").tone(block.tone)
                    block.labels.forEach { badges.appendElement("span").text(it) }
                }
                is HelpBlock.Steps -> {
                    val steps = appendElement("ol").addClass("help-steps")
                    block.steps.forEach { steps.appendElement("li").text(it) }
                }
                is HelpBlock.Table -> table(block)
                is HelpBlock.Grid -> grid(block)
                HelpBlock.Divider -> appendElement("hr").addClass("help-divider")
                is HelpBlock.Html -> appendElement("div").addClass("help-html").html(block.value)
            }
        }
    }

    private fun Element.tone(tone: HelpTone): Element = addClass("tone-${tone.name.lowercase()}")

    private fun Element.grid(grid: HelpBlock.Grid) {
        val row = appendElement("div").addClass("help-grid").attr("style", "--columns:${grid.columns}")
        for ((val title, val tone, val blocks) in grid.cards) {
            val cell = row.appendElement("div").addClass("help-card").tone(tone)
            cell.appendElement("h3").text(title)
            cell.blocks(blocks)
        }
    }

    private fun Element.table(table: HelpBlock.Table) {
        val element = appendElement("table").addClass("help-table")
        val header = element.appendElement("thead").appendElement("tr")
        table.headers.forEach { header.appendElement("th").text(it) }
        val body = element.appendElement("tbody")
        for (cells in table.rows) {
            val row = body.appendElement("tr")
            cells.forEach { row.appendElement("td").text(it) }
        }
    }
}
