package id.psychotez.content

import id.psychotez.content.imports.QuestionFile
import id.psychotez.content.imports.QuestionFileRefused
import id.psychotez.content.model.Block
import id.psychotez.pack.PackGroup
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionFileTest {
    private val example = File("../../docs/question-file.md").readText().substringAfter("```json\n").substringBefore("\n```")

    @Test fun `the example of the manual works`() {
        assertTrue(QuestionFile.isKind(example)); assertFalse(QuestionFile.isKind("""{"v":1,"corrections":[]}""")); assertFalse(QuestionFile.isKind("{"))
        val file = QuestionFile.read(example, setOf("num.table")); assertEquals("f-harbour", file.bankId); assertEquals("fs-harbour", file.copy(stays = true).bankId)
        val section = file.drafts { _, _ -> null }.single(); assertEquals("1", section.items.single().item.printedId); assertTrue(section.stimuli.single().blocks.single() is Block.Table)
        val test = file.packs().single(); assertEquals("f-harbour-full", test.id); assertEquals(PackGroup.OWN, test.group); assertEquals(file.title, test.from)
        assertEquals(listOf("f-harbour:1"), test.sections.single().source.single().sections)
    }

    @Test fun `what is wrong is named without the question`() {
        fun why(text: String, vararg skills: String = arrayOf("num.table")) = runCatching { QuestionFile.read(text, skills.toSet()) }.exceptionOrNull() as QuestionFileRefused
        assertEquals("skill", why(example, "num.series").why); assertEquals("key", why(example.replace("\"ids\": [\"B\"]", "\"ids\": [\"E\"]")).why); assertEquals("shared text", why(example.replace("\"stimulusId\": \"t1\"", "\"stimulusId\": \"t2\"")).why)
        assertTrue(why(example.replaceFirst("\"v\": 1", "\"v\": 7")).newer); assertTrue("also when the newer shape cannot be read at all", why("""{"v":7,"kind":"questions"}""").newer)
        why(example.dropLast(30)).let { assertFalse(it.newer); assertFalse("ships" in it.why) }
    }
}
