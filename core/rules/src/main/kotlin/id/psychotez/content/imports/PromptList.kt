package id.psychotez.content.imports

import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Response

/** A scanned book of interview questions by topic. Its title was put into the sentences at random, and nobody has checked the text. */
class PromptListBank : BankReader {
    override val profileId = "prompt-list"
    override val version = 1
    override val bankId = "pet"
    override val passes = 1
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 0..0, firstReview = true)

    private class Prompt(val id: String, val topic: String, val page: Int) { val lines = ArrayList<String>() }

    override fun sections(file: PageSource) = sequence {
        val prompts = ArrayList<Prompt>(); val hyphens = Hyphens(); var topic = ""; var topics = 0; var last = 0
        pages@ for (n in FIRST_PAGE..file.pageCount) {
            val page = file.page(n) ?: continue
            var top = true; var above = Float.NaN
            for (l in buildLines(page, FOOT, page.height, 1)) {
                hyphens.learn(l)
                val text = l.text.trim()
                if (text.equals("index", ignoreCase = true)) break@pages
                if (top && l.size > TITLE) { if (last > 0 || topics == 0) { topics++; topic = text } else topic += " $text"; last = 0; continue }
                top = false
                // A number that the scan has read wrongly still counts, as long as it goes up by a few.
                val number = NUMBER.find(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in last + 1..last + STEP }
                if (number != null) { last = number; prompts += Prompt("$topics.$number", topic, n) }
                // Dirt on the paper was read as letters. It stands apart from the question.
                val apart = number == null && above - l.y > GAP
                above = if (apart) Float.POSITIVE_INFINITY else l.y
                if (last > 0 && !apart) prompts.last().lines += if (number != null) NUMBER.replace(text, "") else text
            }
        }
        requireEnough(prompts.size, EXPECTED)
        yield(SectionDrafts("ALL", prompts.mapNotNull { p ->
            val text = hyphens.join(p.lines).replace(TITLE_WORDS, " ").replace(SPACES, " ").trim()
            if (text.none(Char::isLetter)) null
            else Draft(ItemDraft(printedId = p.id, sectionCode = "ALL", lang = "en", body = ItemBody(stem = listOf(textBlock(text)), response = Response.Free(SECONDS)), tags = listOf("topic:${p.topic}"), page = p.page), emptyMap())
        }))
    }

    private companion object {
        const val FIRST_PAGE = 9
        const val EXPECTED = 2521
        const val FOOT = 35f
        const val TITLE = 14f
        const val STEP = 3
        const val GAP = 22f
        const val SECONDS = 120
        val NUMBER = Regex("^(\\d{1,3})[.,] ")
        val TITLE_WORDS = Regex("\\s*petroleum engineering professor\\b\\s*", RegexOption.IGNORE_CASE)
        val SPACES = Regex("\\s+")
    }
}
