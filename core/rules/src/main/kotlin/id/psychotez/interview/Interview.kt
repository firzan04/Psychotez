package id.psychotez.interview

import id.psychotez.content.model.Lang
import id.psychotez.pack.Both
import id.psychotez.pack.PackOrigin
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// ---------- questions ----------
@Serializable enum class PromptKind { BEHAVIOUR, MOTIVATION, SITUATION, TECHNICAL }
/** The five things a rating looks at. Technical questions have five of their own. */
@Serializable enum class Point { SITUATION, OWN_ROLE, ACTION, RESULT, FIT, IDEA, REASON, LIMITS, EXAMPLE }

/** @property followUps questions the app asks after an answer in the voice interview */
@Serializable data class InterviewPrompt(val id: String, val kind: PromptKind, val theme: String = "", val prompt: Both, val followUps: List<Both> = emptyList()) {
    val points get() = if (kind == PromptKind.TECHNICAL) listOf(Point.IDEA, Point.REASON, Point.LIMITS, Point.EXAMPLE, Point.FIT) else listOf(Point.SITUATION, Point.OWN_ROLE, Point.ACTION, Point.RESULT, Point.FIT)
}

private val reader = Json { ignoreUnknownKeys = true }
private fun resource(name: String) = checkNotNull(InterviewPrompt::class.java.getResourceAsStream("/interview/$name")) { name }.bufferedReader().use { it.readText() }

/** Forty questions written for this app. */
object OwnPrompts {
    @Serializable private class File(val v: Int, val prompts: List<InterviewPrompt>)
    val all: List<InterviewPrompt> by lazy { reader.decodeFromString(File.serializer(), resource("prompts.json")).prompts }
}

/** For a question from a book, which brings none of its own. */
object GeneralFollowUps {
    val all = listOf(
        Both("Kamu sendiri yang ngapain di situ?", "What exactly was your own part in that?"),
        Both("Gimana kamu tahu kalau hasilnya bagus?", "How did you know that the result was good?"),
        Both("Apa bagian yang paling susah, dan gimana kamu mengatasinya?", "What was the hardest part, and how did you deal with it?"),
        Both("Kalau terjadi lagi sekarang, apa yang bakal kamu ubah?", "What would you do differently today?"),
        Both("Bisa kasih satu contoh yang lebih konkret?", "Can you give me one more concrete example?"),
    )
}

/** A question is not asked again within two weeks while others are left. The kinds take turns, so that no run is all of one kind. */
fun pickPrompts(all: List<InterviewPrompt>, count: Int, usedAt: Map<String, Long>, now: Long, random: Random): List<InterviewPrompt> {
    val fresh = { p: InterviewPrompt -> (usedAt[p.id] ?: 0) < now - TWO_WEEKS }; val kinds = all.groupBy { it.kind }.mapValues { (_, list) ->
        // Among the ones used lately, the one that was asked longest ago comes first.
        val (new, old) = list.partition(fresh); ArrayDeque(new.shuffled(random) + old.sortedBy { usedAt[it.id] })
    }
    val chosen = ArrayList<InterviewPrompt>(); val seenThemes = HashSet<String>(); var turn = 0
    fun take(only: (InterviewPrompt) -> Boolean): Boolean {
        for (step in TURNS.indices) {
            val list = kinds[TURNS[(turn + step) % TURNS.size]] ?: continue; val at = list.indexOfFirst { only(it) && it.theme !in seenThemes }.takeIf { it >= 0 } ?: list.indexOfFirst(only); if (at < 0) continue
            val p = list.removeAt(at); chosen += p; if (p.theme.isNotEmpty()) seenThemes += p.theme; turn += step + 1; return true
        }
        return false
    }
    while (chosen.size < count && (take(fresh) || take { true })) Unit
    return chosen
}
private const val TWO_WEEKS = 14 * 86_400_000L
private val TURNS = listOf(PromptKind.MOTIVATION, PromptKind.BEHAVIOUR, PromptKind.BEHAVIOUR, PromptKind.SITUATION, PromptKind.BEHAVIOUR, PromptKind.TECHNICAL)

// ---------- formats ----------
/**
 * @property prepareSeconds 0 without a countdown: the person starts when ready
 * @property newTakes how often an answer may be repeated. Null without a limit
 * @property strict notes disappear while the camera records
 * @property patienceMs only without a camera: silence that ends an answer. Null when only the button ends it
 * @property lead only without a camera: who thinks of the questions after an answer
 */
@Serializable data class InterviewFormat(
    val id: String, val title: Both, val style: String? = null, val questions: Int, val prepareSeconds: Int, val answerSeconds: Int, val newTakes: Int?, val strict: Boolean,
    val origin: PackOrigin = PackOrigin.TEMPLATE, val checkedOn: String? = null, val note: Both? = null, val patienceMs: Int? = null, val lead: Lead = Lead.PHONE,
) {
    val longestSeconds get() = questions * (prepareSeconds + answerSeconds)
    init { require(questions in 1..15 && answerSeconds in 10..600 && prepareSeconds in 0..300) }
}
@Serializable enum class Lead {
    /** Every question was written before. */
    PHONE,
    /** A model thinks of the second question, from what it has just heard. */
    MODEL,
    /** Gemini leads the whole conversation by voice. */
    LIVE,
}
object InterviewFormats {
    val PREPARE = listOf(0, 15, 30, 60); val ANSWER = listOf(60, 120, 180); val TAKES = listOf(0, 1, null)
    val all = listOf(
        InterviewFormat("int-train", Both("Latihan bebas", "Free practice"), null, 3, 0, 180, null, strict = false),
        InterviewFormat("int-hirevue", Both("Wawancara satu arah", "One-way interview"), "HireVue", 6, 30, 180, 1, strict = true, PackOrigin.PUBLISHER, "2026-12-31", Both("Waktunya dari penerbit. Jumlah kesempatan mengulang ditentukan tiap perusahaan, jadi angka di sini cuma contoh.", "The times come from the publisher. Every employer chooses the number of new takes, so the one here is an example.")),
        InterviewFormat("int-sova", Both("Wawancara video", "Video interview"), "Sova", 5, 60, 180, 0, strict = true, PackOrigin.PUBLISHER, "2026-12-31", Both("Waktunya dari halaman bantuan Sova. Jumlah pertanyaannya cuma contoh.", "The times come from the help pages of Sova. The number of questions is an example.")),
        InterviewFormat("int-ai", Both("Wawancara AI", "AI interview"), "Talentics", 6, 30, 120, 0, strict = true, note = Both("Cuma contoh. Penerbitnya nggak mengumumkan angka buat format ini.", "An example. The publisher gives no numbers for this format.")),
    )
    /** A conversation without a camera. It asks one more question after each answer. */
    val voice = InterviewFormat("int-voice", Both("Wawancara suara", "Voice interview"), null, 5, 0, 180, 0, strict = false, patienceMs = 1_400)
    val PATIENCE = listOf(1_400, 2_500, null)
    fun of(id: String) = (all + voice).first { it.id == id }
}

// ---------- the way through a run ----------
enum class StudioPart { INTRO, PREPARE, RECORDING, CHECKING, TAKE_DONE, DONE }
/** How a recording ended. Everything but GOOD gives a new take that does not count. */
@Serializable enum class TakeEnd { GOOD, INTERRUPTED, NO_SPACE, NO_PICTURE, NO_SOUND, BROKEN; val free get() = this != GOOD; val kept get() = this == GOOD || this == INTERRUPTED || this == NO_SPACE }

/** What a finished recording is worth, from what the recorder said and from what is really in the file. @param left the app was left, or a call came in */
fun takeEnd(noSpace: Boolean, failed: Boolean, left: Boolean, silent: Boolean, picture: Boolean, sound: Boolean, durationMs: Long): TakeEnd = when {
    durationMs <= 0 || (!picture && !sound) -> TakeEnd.BROKEN
    !picture -> TakeEnd.NO_PICTURE
    !sound || silent -> TakeEnd.NO_SOUND
    noSpace -> TakeEnd.NO_SPACE
    left || failed -> TakeEnd.INTERRUPTED
    else -> TakeEnd.GOOD
}
/** Goes on with a run that was left: the first question without a usable answer comes next. @param kept places that have one. @param takes takes of that next question so far */
fun resumed(format: InterviewFormat, count: Int, kept: Set<Int>, takes: (Int) -> Int): Studio {
    val at = (0 until count).firstOrNull { it !in kept } ?: return Studio(format, count, count - 1, StudioPart.DONE)
    return Studio(format, count, at, take = takes(at) + 1)
}
/**
 * @property at the question, counted from 0
 * @property take the take of this question, counted from 1
 * @property used new takes that counted
 */
data class Studio(val format: InterviewFormat, val count: Int, val at: Int = 0, val part: StudioPart = StudioPart.INTRO, val take: Int = 1, val used: Int = 0, val end: TakeEnd? = null) {
    val mayRepeat get() = part == StudioPart.TAKE_DONE && (end?.free == true || format.newTakes == null || used < format.newTakes)
    val last get() = at == count - 1
    /** Null without a limit. */
    val left: Int? get() = format.newTakes?.let { it - used }
    fun start() = on(StudioPart.INTRO) { copy(part = StudioPart.PREPARE) }
    fun record() = on(StudioPart.PREPARE) { copy(part = StudioPart.RECORDING, end = null) }
    fun stopped() = on(StudioPart.RECORDING) { copy(part = StudioPart.CHECKING) }
    fun checked(end: TakeEnd) = on(StudioPart.CHECKING) { copy(part = StudioPart.TAKE_DONE, end = end) }
    fun again() = if (!mayRepeat) this else copy(part = StudioPart.PREPARE, take = take + 1, used = if (end!!.free) used else used + 1, end = null)
    fun next() = on(StudioPart.TAKE_DONE) { if (last) copy(part = StudioPart.DONE) else copy(at = at + 1, part = StudioPart.PREPARE, take = 1, used = 0, end = null) }
    private inline fun on(at: StudioPart, step: () -> Studio) = if (part == at) step() else this
}

/** Bytes that a take of [seconds] can need: picture and sound, with a fifth on top, and room for the phone itself. */
fun spaceFor(seconds: Int, bitsPerSecond: Long = 6_000_000, soundBits: Long = 128_000) = (bitsPerSecond + soundBits) / 8 * seconds * 6 / 5 + 200_000_000

// ---------- scenes ----------
@Serializable enum class Shape { ROUND, SQUARE, TRIANGLE }
@Serializable enum class Place { WORKSHOP, OFFICE, MEETING_ROOM, CORRIDOR, SITE, PHONE }
@Serializable enum class Mood { CALM, HURRIED, WORRIED, ANNOYED, HAPPY, SAD }
@Serializable data class Figure(val id: String, val name: String, val shape: Shape)
@Serializable data class Scene(val place: Place, val speaker: String, val mood: Mood, val line: Both)
/** A workplace scene that the app draws itself, so it is never an empty screen. @property points what a strong answer does */
@Serializable data class Story(val id: String, val title: Both, val cast: List<Figure>, val scenes: List<Scene>, val question: Both, val points: List<Both>) {
    /** So that the question can be answered in front of the camera. */
    val prompt get() = InterviewPrompt(id, PromptKind.SITUATION, prompt = question)
    fun figure(id: String) = cast.first { it.id == id }
    companion object {
        @Serializable private class File(val v: Int, val stories: List<Story>)
        val all: List<Story> by lazy { reader.decodeFromString(File.serializer(), resource("stories.json")).stories }
        /** How long a line stays when no voice speaks it. */
        fun readingMillis(line: String) = 2_000L + 60L * line.length
    }
}
fun Scene.line(lang: Lang) = line.of(lang)
