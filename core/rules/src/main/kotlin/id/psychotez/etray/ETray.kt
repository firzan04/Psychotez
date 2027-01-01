package id.psychotez.etray

enum class Lane { HARM, LEGAL_TODAY, UNBLOCKS, OTHER }

data class TriageMessage(val sender: String, val templateId: String, val lane: Lane)
data class TriageItem(val id: String, val messages: List<TriageMessage>, val options: List<String>) {
    /** The single message in the highest lane present. Fails loudly on an ambiguous item. */
    val key: String get() {
        val best = messages.minOf { it.lane }
        return messages.single { it.lane == best }.sender
    }
}

data class DiaryEntry(val id: String, val startMin: Int, val endMin: Int)

/** Touching ends (10:30 and 10:30) do not overlap. */
fun overlaps(a: DiaryEntry, b: DiaryEntry) = a.startMin < b.endMin && b.startMin < a.endMin

fun overlappingPairs(d: List<DiaryEntry>): List<Pair<String, String>> =
    d.indices.flatMap { i -> (i + 1 until d.size).filter { overlaps(d[i], d[it]) }.map { d[i].id to d[it].id } }

data class MailKey(val id: String, val arriveSec: Int, val lane: Lane, val best: Char, val worst: Char)
data class MailAnswer(val lane: Lane?, val most: Char?, val least: Char?, val closedSec: Int?)

data class MailScore(val lanePoints: Int, val mostPoints: Int, val leastPoints: Int) { val total get() = lanePoints + mostPoints + leastPoints }

/** 0 to 6 points a message: lane 2, most effective 2, least effective 2. */
fun scoreMail(key: MailKey, a: MailAnswer): MailScore {
    val lane = when { a.lane == null -> 0; a.lane == key.lane -> 2; kotlin.math.abs(a.lane.ordinal - key.lane.ordinal) == 1 -> 1; else -> 0 }
    val most = when (a.most) { null -> 0; key.best -> 2; key.worst -> 0; else -> 1 }
    val least = when (a.least) { null -> 0; key.worst -> 2; key.best -> 0; else -> 1 }
    return MailScore(lane, most, least)
}

/**
 * Order quality: of all pairs where both messages were already in the inbox when the first one
 * was closed and their lanes differ, the share closed in lane order. Null when no such pair exists.
 */
fun orderQuality(keys: List<MailKey>, answers: Map<String, MailAnswer>): Double? {
    var good = 0; var all = 0
    val closed = keys.mapNotNull { k -> answers[k.id]?.closedSec?.let { k to it } }.sortedBy { it.second }
    for (i in closed.indices) for (j in i + 1 until closed.size) {
        val (first, t) = closed[i]; val (second, _) = closed[j]
        if (second.arriveSec > t || first.lane == second.lane) continue
        all++; if (first.lane < second.lane) good++
    }
    return if (all == 0) null else good.toDouble() / all
}

// ---------- Generated items in the source format ----------
/** Written for this app, not taken from the book that has this kind of question. [TriageMaker] holds the texts. */
val TEMPLATES: Map<Lane, List<String>> = mapOf(
    Lane.HARM to listOf("smoke_socket", "bare_wire", "loose_rail", "allergy_label"),
    Lane.LEGAL_TODAY to listOf("work_permit", "emission_report", "lease_notice"),
    Lane.UNBLOCKS to listOf("gate_pass", "price_list", "door_key"),
    Lane.OTHER to listOf("newsletter", "parking_poll", "birthday_card", "printer_demo"),
)
val SENDERS = listOf("Adit", "Bella", "Citra", "Dimas", "Elin", "Fajar", "Gita", "Hasan", "Intan",
    "Joko", "Kirana", "Lukman", "Maya", "Nico", "Oki", "Putri", "Rafi", "Sinta")

fun generateTriage(id: String, seed: Long): TriageItem {
    val rng = kotlin.random.Random(seed)
    val top = listOf(Lane.HARM, Lane.LEGAL_TODAY, Lane.UNBLOCKS).random(rng)
    val lower = Lane.entries.filter { it > top }.flatMap { lane -> TEMPLATES.getValue(lane).map { lane to it } }
    val picks = (listOf(top to TEMPLATES.getValue(top).random(rng)) + lower.shuffled(rng).take(4)).shuffled(rng)
    val names = SENDERS.shuffled(rng).take(5)
    val messages = picks.mapIndexed { i, (lane, text) -> TriageMessage(names[i], text, lane) }
    val right = messages.minBy { it.lane }.sender
    val options = ((names - right).shuffled(rng).take(3) + right).shuffled(rng)
    return TriageItem(id, messages, options)
}

data class DiaryItem(val entries: List<DiaryEntry>, val options: List<Pair<String, String>>, val key: Pair<String, String>)

fun generateDiary(seed: Long): DiaryItem {
    val rng = kotlin.random.Random(seed)
    val labels = listOf("supplier_visit", "team_talk", "training", "fire_drill")
    while (true) {                                                     // about one try in three succeeds
        val entries = labels.map { label ->
            val start = 540 + 30 * rng.nextInt(8)                      // 09:00 to 12:30
            DiaryEntry(label, start, start + listOf(30, 60, 90).random(rng))
        }
        val key = overlappingPairs(entries).singleOrNull() ?: continue
        val all = labels.indices.flatMap { i -> (i + 1 until 4).map { labels[i] to labels[it] } }
        return DiaryItem(entries, ((all - key).shuffled(rng).take(3) + key).shuffled(rng), key)
    }
}
