package com.assessforge.proedge

import com.assessforge.proedge.core.importer.BankSaver
import com.assessforge.proedge.core.importer.DemoSet
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.CheckRules
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.SectionDrafts
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Rights
import id.psychotez.content.model.Run
import id.psychotez.personality.Instrument
import id.psychotez.personality.ScoringData
import id.psychotez.personality.bookKeys
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/** A bank for tests, large enough for Checks. Every question is made up here. */
object Invented {
    val SKILLS = listOf("log.figure_series", "log.figure_odd", "log.letter_pattern", "num.series", "num.percent", "num.rate", "ver.true_false", "ver.analogy", "ver.completion", "log.syllogism", "log.seating", "log.conditional", "spa.rotation", "spa.cube_net", "spa.mirror")
    private val THINGS = listOf("apples", "boats", "candles", "doors", "engines", "flags", "gloves", "hats", "islands", "jars", "kites", "lamps", "maps", "nails", "onions", "pens", "quilts", "ropes", "shoes", "tents")
    private val PLACES = listOf("harbour", "market", "school", "forest", "station", "bakery", "museum", "garden")

    private fun text(t: String) = ContentJson.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(Block.serializer()), listOf(Block.Text(listOf(Run(t)))))
    /** @param each questions per skill. The right option is always the one whose text ends with "right". */
    suspend fun install(parts: TestParts, each: Int = 24, skills: List<String> = SKILLS, into: ContentDatabase = parts.content()) {
        val items = buildJsonArray { for ((s, skill) in skills.withIndex()) for (n in 0 until each) add(buildJsonObject {
            val right = "ABCDE"[(n * 7 + s) % 5].toString(); val thing = THINGS[n % THINGS.size]; val place = PLACES[(n / THINGS.size + s) % PLACES.size]
            put("id", JsonPrimitive("$skill-$n")); put("skill", JsonPrimitive(skill)); put("level", JsonPrimitive(1 + n % 5)); put("seconds", JsonPrimitive(40)); put("key", ContentJson.encodeToJsonElement(AnswerKey.serializer(), AnswerKey.Choice(listOf(right))))
            put("en", buildJsonObject {
                put("stem", text("$skill: how many $thing are in the $place on day ${n + 1}?"))
                put("response", ContentJson.encodeToJsonElement(Response.serializer(), Response.Choice("ABCDE".map { o -> Option("$o", listOf(Block.Text(listOf(Run("$thing ${s * 100 + n} $o" + if ("$o" == right) " right" else ""))))) })))
                put("why", text("Count the $thing."))
            })
        }) }
        val json = JsonObject(mapOf("v" to JsonPrimitive(1), "shared" to buildJsonArray { }, "items" to items)).toString()
        DemoSet(into, parts.catalogue(), { json }, bank = "made:test").install()
    }

    /** The form of the workbook with the ten questionnaires: 500 items, and not one sentence of the book. */
    suspend fun instruments(parts: TestParts) {
        fun words(t: String) = listOf(Block.Text(listOf(Run(t))))
        fun option(id: Char, t: String) = Option("$id", words(t))
        fun label(id: Char, t: String) = Label("$id", t)
        fun body(i: Instrument, n: Int): ItemBody { val w = THINGS[n % THINGS.size]; val p = PLACES[n % PLACES.size]; return when (i) {
            Instrument.P1 -> ItemBody(stem = emptyList(), response = Response.Matrix(listOf(Option("M", words("Most")), Option("L", words("Least"))), "ABCD".map { label(it, "I count ${n + 1} $w in the $p, way $it") }, true))
            Instrument.P7 -> ItemBody(stem = words("Situation ${n + 1}: somebody takes the $w from the $p."), response = Response.Matrix(listOf(Option("B", words("Best")), Option("W", words("Worst"))), "ABCD".map { label(it, "Talk about the $w, way $it") }, true))
            Instrument.P2 -> ItemBody(stem = words("I like $w in the $p ${n + 1}."), response = Response.Matrix(listOf(Option("1", emptyList())), "12345".map { label(it, "$it") }))
            Instrument.P3 -> ItemBody(stem = emptyList(), response = Response.Order("ABCD".map { label(it, "$w${n + 1} $it") }))
            Instrument.P4 -> ItemBody(stem = emptyList(), response = Response.Choice("ABCD".map { option(it, "$p${n + 1} $it") }, 0, 4))
            Instrument.P5 -> ItemBody(stem = words("I keep my $w in the $p ${n + 1}."), response = Response.Choice(listOf(option('T', "True"), option('F', "False"))))
            Instrument.P6 -> ItemBody(stem = words("In the $p ${n + 1} I prefer"), response = Response.Choice("ab".map { option(it, "$w $it") }))
            Instrument.P8 -> ItemBody(stem = words("Which paragraph fits?"), response = Response.Choice("ABC".map { option(it, "I have always counted ${n + 1} $w in the $p. People who know me would say so too, and it is way $it.") }))
            Instrument.P9 -> ItemBody(stem = words("At the $p ${n + 1} I look for"), response = Response.Choice("abc".map { option(it, "$w $it") }))
            Instrument.P10 -> ItemBody(stem = words("I sort the $w in the $p ${n + 1}"), response = Response.QSort(listOf(label('1', "I sort the $w in the $p ${n + 1}")), (-3..3).zip(listOf(3, 6, 9, 14, 9, 6, 3)).toMap()))
        } }
        val job = parts.content().imports().let { dao -> dao.job(dao.begin(SourceFileEntity("made-instruments", "invented.pdf", 1, 1, "ppm", null, Rights.OWN_WORK, 0), ImportJobEntity(0, "made-instruments", "ppm", 1, JobState.RUNNING, null, 0, null)))!! }
        val reader = object : BankReader {
            override val profileId = "ppm"
            override val version = 1
            override val bankId = "ppm"
            override val passes = 1
            override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 0..9)
            override fun sections(file: PageSource) = emptySequence<SectionDrafts>()
        }
        val saver = BankSaver(parts.content(), parts.catalogue(), reader, Corrections(emptyList(), "made"), job) { 0 }; saver.open(); val keys = ScoringData.current.bookKeys()
        for (i in Instrument.entries) saver.save(SectionDrafts("${i.ordinal + 1}", List(Instrument.ITEMS) { n -> val id = "%d.%02d".format(i.ordinal + 1, n + 1); Draft(ItemDraft(id, "${i.ordinal + 1}", null, "en", body(i, n), keys[id], explanation = if (i == Instrument.P7) words("Ask first, then act.") else emptyList(), page = 1), emptyMap()) }, emptyList()))
        saver.finish(); parts.content().imports().dropJob(job.id)
    }
}
