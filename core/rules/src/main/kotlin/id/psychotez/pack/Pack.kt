package id.psychotez.pack

import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Usage
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable data class Both(val id: String, val en: String) { fun of(lang: Lang) = if (lang == Lang.ID) id else en }

/** Where the numbers of a format come from. The first screen always says it. */
@Serializable enum class PackOrigin { PUBLISHER, SECOND_HAND, TEMPLATE }
@Serializable enum class ClockKind { TOTAL, SECTION, ITEM, NONE }
@Serializable enum class OnTimeout { SUBMIT_SELECTED, COUNT_WRONG }
@Serializable enum class PickKind { FIXED, RANDOM, ADAPTIVE, STAIRS }
@Serializable(BackSerializer::class) enum class Back { YES, NO, SECTION }
/** The screen that runs the pack. */
@Serializable enum class Runner { QUESTIONS, TAP_GRID, NUMBER_SHEET, ETRAY, GAMES }
@Serializable enum class PackGroup { SHORT, COMPANY, GAMES, PAPER, WORK, OWN }

/** Which questions a part takes. Empty lists mean "any". */
@Serializable data class Source(
    val skills: List<String> = emptyList(), val types: List<ItemType> = emptyList(), val banks: List<String> = emptyList(), val sections: List<String> = emptyList(),
    val usage: Usage = Usage.PRACTICE,
    /** Makes its own questions, without end. */
    val generator: String? = null,
    /** A list that comes with the app, such as "listening" or "code". */
    val list: String? = null,
)

@Serializable data class PackSection(
    val title: Both,
    @Serializable(CountSerializer::class) val count: Int? = null,          // null = until the time is up
    val seconds: Int? = null, val secondsFirst: Int? = null, val secondsNext: Int? = null,
    /** So many questions in a row share a text or table. */
    val groupSize: Int = 1,
    val pick: PickKind = PickKind.RANDOM,
    val level: Int? = null,
    /** Seconds per question for the levels 1 to 5, and 0 for no clock. The level is chosen before the start. */
    val secondsByLevel: List<Int> = emptyList(),
    /** Questions come from all sources in turn. Otherwise the first source that still has new questions is used. */
    val mix: Boolean = false,
    /** So many texts or tables lie side by side behind tabs. */
    val tabs: Int = 1,
    val source: List<Source> = emptyList(),
) {
    /** Seconds for the question at [index] when each has its own clock. */
    fun itemSeconds(index: Int): Int? = if (index % groupSize == 0) secondsFirst ?: secondsNext else secondsNext ?: secondsFirst
}

@Serializable data class Pack(
    val id: String, val v: Int = 1, val title: Both, val about: Both? = null,
    val formatOf: String? = null, val origin: PackOrigin = PackOrigin.TEMPLATE, val checkedOn: String? = null, val group: PackGroup = PackGroup.COMPANY,
    val clock: ClockKind = ClockKind.TOTAL, val seconds: Int? = null,
    val calculator: Boolean = false, val scratchpad: Boolean = true,
    val back: Back = Back.NO, val wrongPoints: Int = 0, val onTimeout: OnTimeout = OnTimeout.SUBMIT_SELECTED,
    /** The user chooses a level from 1 to 5 before the start. */
    val levels: Boolean = false,
    /** Said before the start, such as a rule that others report but nobody confirms. */
    val note: Both? = null,
    val runner: Runner = Runner.QUESTIONS, val screen: String? = null,
    val sections: List<PackSection> = emptyList(),
    /** How long a sheet, a scene or a set goes on, shortest first. The user picks one before the start, and the run keeps only that one. */
    val sizes: List<Size> = emptyList(),
    /** Set on a copy that the user has changed. */
    val copyOf: String? = null,
    /** The name of the question file that brought the pack. */
    val from: Both? = null,
) {
    /** All seconds of the pack, or null when a part has no clock. */
    val totalSeconds: Int? get() = when (clock) {
        ClockKind.TOTAL -> seconds
        ClockKind.SECTION -> sections.map { it.seconds }.takeIf { null !in it }?.sumOf { it!! }
        ClockKind.ITEM -> sections.map { s -> s.count?.let { n -> (0 until n).map { s.itemSeconds(it) }.takeIf { null !in it }?.sumOf { it!! } } }.takeIf { null !in it }?.sumOf { it!! }
        ClockKind.NONE -> null
    }
    /** The pack at the level that the user chose. */
    fun at(level: Int): Pack {
        val new = sections.map { s -> val t = s.secondsByLevel.getOrNull(level - 1); s.copy(level = level, secondsFirst = t?.takeIf { it > 0 } ?: s.secondsFirst, secondsByLevel = emptyList()) }
        return copy(sections = new, clock = if (clock == ClockKind.ITEM && new.all { it.itemSeconds(0) == null }) ClockKind.NONE else clock)
    }
    val questions: Int? get() = sections.map { it.count }.takeIf { it.isNotEmpty() && null !in it }?.sumOf { it!! }
}

/** @property n sheets, columns or intervals */
@Serializable data class Size(val n: Int, val seconds: Int)
fun Pack.sized(size: Size): Pack = copy(sizes = listOf(size), seconds = size.seconds)

/** Reads the packs of the app and of the user. */
val PackJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
@Serializable data class PackFile(val v: Int, val packs: List<Pack>)

/** What a bank that is too small allows. Nothing is ever filled up in silence. */
data class Shortage(val section: Int, val want: Int, val have: Int)
/** As many questions as there are, and a clock that is shorter by the same part. */
fun Pack.shortened(have: Map<Int, Int>): Pack {
    fun part(i: Int, n: Int?) = sections[i].count?.let { want -> n?.let { it * have.getValue(i) / want } } ?: n
    val left = sections.withIndex().filter { (i, _) -> have[i] != 0 }
    val new = left.map { (i, s) -> if (i in have) s.copy(count = have[i], seconds = part(i, s.seconds)) else s }
    val before = questions; val after = new.map { it.count }.takeIf { null !in it }?.sumOf { it!! }
    return copy(sections = new, seconds = if (before != null && after != null && before > 0) seconds?.let { it * after / before } else seconds)
}

internal object CountSerializer : KSerializer<Int?> {
    override val descriptor = PrimitiveSerialDescriptor("count", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Int? = (decoder as JsonDecoder).decodeJsonElement().jsonPrimitive.intOrNull
    override fun serialize(encoder: Encoder, value: Int?) = (encoder as JsonEncoder).encodeJsonElement(value?.let { JsonPrimitive(it) } ?: JsonPrimitive("UNTIL_TIME"))
}
internal object BackSerializer : KSerializer<Back> {
    override val descriptor = PrimitiveSerialDescriptor("back", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Back = (decoder as JsonDecoder).decodeJsonElement().jsonPrimitive.let { it.booleanOrNull?.let { yes -> if (yes) Back.YES else Back.NO } ?: Back.valueOf(it.content) }
    override fun serialize(encoder: Encoder, value: Back) = (encoder as JsonEncoder).encodeJsonElement(when (value) { Back.YES -> JsonPrimitive(true); Back.NO -> JsonPrimitive(false); Back.SECTION -> JsonPrimitive("SECTION") })
}
