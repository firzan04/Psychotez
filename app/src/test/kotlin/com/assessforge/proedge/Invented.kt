package com.assessforge.proedge

import com.assessforge.proedge.core.importer.DemoSet
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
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
    suspend fun install(parts: TestParts, each: Int = 24, skills: List<String> = SKILLS) {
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
        DemoSet(parts.content(), parts.catalogue(), { json }, bank = "made:test").install()
    }
}
