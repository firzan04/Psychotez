package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response

/** A plain list of 30 questions: twenty pairs that are the same or not, and ten patterns to find again. */
class PlainListBank : BankReader {
    override val profileId = "plain-list"
    override val version = 1
    override val bankId = "pst"
    override val passes = 1
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = if (section == "C") 3..3 else 2..2)

    private class Question(val number: Int, val section: String, val page: Int, val text: String, val options: MutableList<String> = ArrayList())

    override fun sections(file: PageSource) = sequence {
        val questions = LinkedHashMap<Int, Question>(); val keys = HashMap<Int, String>(); val tasks = HashMap<String, String>()
        var section = ""; var inKeys = false; var open: Question? = null
        for (n in 1..file.pageCount) for (l in file.page(n)?.let { buildLines(it, 0f, it.height, 1) }.orEmpty()) {
            val t = l.text.replace(SPACES, " ").trim()
            if (t.startsWith("Kunci Jawaban")) { inKeys = true; continue }
            PART.find(t)?.let { section = it.groupValues[1]; open = null }?.let { continue }
            if (inKeys) { KEY.find(t)?.let { (keys.putIfAbsent(it.groupValues[1].toInt(), it.groupValues[2])) }; continue }
            val m = PAIR.find(t) ?: PATTERN.find(t)
            val now = open
            if (m != null) {
                val q = Question(m.groupValues[1].toInt(), section, n, t.substringAfter(". "))
                questions[q.number] = q; open = q
            } else if (now != null) now.options += OPTION.findAll(t).map { it.groupValues[1].trim() }
            else if (section.isNotEmpty()) tasks[section] = t
        }
        requireEnough(questions.size, EXPECTED)
        for ((code, own) in questions.values.groupBy { it.section }) yield(SectionDrafts(code, own.map { q -> draft(q, keys[q.number]) }, instruction = listOfNotNull(tasks[code]?.let(::textBlock)), instructionLang = "id"))
    }

    private fun draft(q: Question, printed: String?): Draft {
        // Comparing the two sides gives the answer, whatever the list says.
        val right = if (q.section == "C") q.options.indexOf(q.text.substringAfter(": ")).takeIf { it >= 0 }?.let { 'A' + it }
        else q.text.split(" — ").let { (a, b) -> if (a == b) 'A' else 'B' }
        val key = right?.let { AnswerKey.Choice(listOf(it.toString())) }
        val item = ItemDraft(
            printedId = q.number.toString(), sectionCode = q.section, lang = "id",
            body = ItemBody(stem = listOf(textBlock(q.text)), response = Response.Choice(q.options.mapIndexed { i, o -> Option(('A' + i).toString(), listOf(textBlock(o))) })),
            key = printed?.let { AnswerKey.Choice(listOf(it)) }, keyOrigin = printed?.let { "PRINTED" }, page = q.page,
        )
        return Draft(item, emptyMap(), computed = key.takeIf { it != item.key })
    }

    private companion object {
        const val EXPECTED = 30
        val SPACES = Regex("\\s+")
        val PART = Regex("^Bagian ([ABC])\\b")
        val PAIR = Regex("^(\\d+)\\. .+ — .+$")
        val PATTERN = Regex("^(\\d+)\\. Pola: .+$")
        val KEY = Regex("^(\\d+)\\. ([ABC])$")
        val OPTION = Regex("[ABC]\\. (.+?)(?=\\s+[ABC]\\. |$)")
    }
}
