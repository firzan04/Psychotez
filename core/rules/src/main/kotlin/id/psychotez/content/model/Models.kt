package id.psychotez.content.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

val ContentJson = Json {
    classDiscriminator = "k"
    encodeDefaults = false
    ignoreUnknownKeys = true       // an older app can open newer content
    explicitNulls = false
}

/** style bits: 1 bold, 2 italic, 4 superscript, 8 subscript, 16 monospace, 32 blank to fill */
@Serializable data class Run(val t: String, val s: Int = 0)

@Serializable sealed interface Block {
    @Serializable @SerialName("text") data class Text(val runs: List<Run>) : Block
    @Serializable @SerialName("table") data class Table(val header: List<String>, val rows: List<List<String>>, val numericCols: List<Int> = emptyList()) : Block
    @Serializable @SerialName("fig") data class Figure(val asset: String, val alt: String) : Block
    @Serializable @SerialName("draw") data class Drawn(val recipe: String, val params: JsonObject, val alt: String) : Block
    /** shown for [seconds], then hidden while the question goes on (memory items) */
    @Serializable @SerialName("hold") data class Hold(val blocks: List<Block>, val seconds: Int) : Block
    /** Several pages behind tabs, of which only one can be seen at a time. */
    @Serializable @SerialName("tabs") data class Tabs(val pages: List<Page>) : Block
    /** Spoken by the phone. The words are shown only after the answer. */
    @Serializable @SerialName("speech") data class Speech(val lines: List<Line>) : Block
    /** Lines of a program, with a number in front of each. */
    @Serializable @SerialName("code") data class Code(val text: String, val language: String = "") : Block

    @Serializable data class Page(val title: String, val blocks: List<Block>)
    /** [voice] is A or B. */
    @Serializable data class Line(val voice: String, val text: String)
}

@Serializable data class Option(val id: String, val blocks: List<Block>)
@Serializable enum class FieldKind { INTEGER, DECIMAL, WORDS, CHOICE }
@Serializable data class Field(val id: String, val label: String, val kind: FieldKind, val choices: List<String> = emptyList())
@Serializable data class Label(val id: String, val text: String)

@Serializable sealed interface Response {
    /** SINGLE_CHOICE (max 1), MULTI_CHOICE, FORCED_CHOICE */
    @Serializable @SerialName("choice") data class Choice(val options: List<Option>, val min: Int = 1, val max: Int = 1) : Response
    /** NUMERIC, TEXT, FIELDS */
    @Serializable @SerialName("fields") data class Fields(val fields: List<Field>) : Response
    /** SOLUTION_SET: any [need] different members of the solution set */
    @Serializable @SerialName("solutions") data class Solutions(val names: List<String>, val need: Int) : Response
    /** CELL_SELECT: cell ids are "r{row}c{col}", 1-based; labels are row-major. [snake]: every second row is read from right to left. [orNone]: marking nothing is an answer too */
    @Serializable @SerialName("cells") data class Cells(val rows: Int, val cols: Int, val labels: List<String> = emptyList(), val assets: List<String> = emptyList(), val exactly: Int? = null, val snake: Boolean = false, val orNone: Boolean = false) : Response
    /** PAIRING */
    @Serializable @SerialName("pairs") data class Pairs(val members: List<Label>, val pairCount: Int) : Response
    /** SEQUENCE: put all members in order */
    @Serializable @SerialName("order") data class Order(val members: List<Label>) : Response
    /** MATRIX: one column per row; also LIKERT and RATING with 1..n columns */
    @Serializable @SerialName("matrix") data class Matrix(val rows: List<Option>, val columns: List<Label>, val columnsUnique: Boolean = false) : Response
    /** CLOZE: one option list per blank, blanks numbered in reading order */
    @Serializable @SerialName("cloze") data class Cloze(val blanks: List<List<Label>>) : Response
    /** Q_SORT: capacities by column value */
    @Serializable @SerialName("qsort") data class QSort(val cards: List<Label>, val capacity: Map<Int, Int>) : Response
    /** PROMPT: free answer, never auto-scored */
    @Serializable @SerialName("free") data class Free(val maxSeconds: Int) : Response
    /** A task with its own drawing and rules, see [id.psychotez.board.Board]. */
    @Serializable @SerialName("play") data class Play(val kind: String, val task: JsonElement) : Response
}

@Serializable data class ItemBody(val v: Int = 1, val stem: List<Block>, val response: Response)

@Serializable sealed interface AnswerKey {
    @Serializable @SerialName("choice") data class Choice(val ids: List<String>) : AnswerKey
    /** field id -> accepted canonical values; tolerance applies to DECIMAL fields */
    @Serializable @SerialName("fields") data class Fields(val values: Map<String, List<String>>, val tolerance: String = "0") : AnswerKey
    /** any assignment that satisfies every equation is right; printed is only an example */
    @Serializable @SerialName("equations") data class Equations(val equations: List<String>, val min: Int, val max: Int, val printed: List<Map<String, Int>>) : AnswerKey
    @Serializable @SerialName("cells") data class Cells(val ids: List<String>) : AnswerKey
    @Serializable @SerialName("pairs") data class Pairs(val pairs: List<List<String>>) : AnswerKey
    /** [also]: other orders that are just as right */
    @Serializable @SerialName("order") data class Order(val ids: List<String>, val also: List<List<String>> = emptyList()) : AnswerKey
    @Serializable @SerialName("matrix") data class Matrix(val columnByRow: Map<String, String>) : AnswerKey
    @Serializable @SerialName("cloze") data class Cloze(val ids: List<String>) : AnswerKey
    /** RATING: consensus 1..5 per row, scored by distance */
    @Serializable @SerialName("ratings") data class Ratings(val byRow: Map<String, Int>, val span: Int = 4) : AnswerKey
    /** The task itself says what is right. */
    @Serializable @SerialName("rules") data object Rules : AnswerKey
    /** instruments: response id -> (scale -> points); no right answer */
    @Serializable @SerialName("scales") data class Scales(val points: Map<String, Map<String, Int>>) : AnswerKey
}

/** Vector figure: coordinates in points, origin top-left, y down. */
@Serializable data class VectorFigure(val v: Int = 1, val w: Float, val h: Float, val ops: List<VectorOp>)
@Serializable data class VectorOp(
    val d: String,                  // SVG path data: M, L, C, Z with two decimals
    val f: String? = null,          // fill as RRGGBB, null = none
    val s: String? = null,          // stroke as RRGGBB, null = none
    val sw: Float = 0f,             // stroke width in points
    val da: List<Float> = emptyList(), // length of a dash and of the gap after it
    val t: String? = null,          // glyph text drawn at the path's M point
    val ts: Float = 0f,             // glyph size in points
)

/** One question as parsed from the file, before validation. Stored in import_candidate.draft_json. */
@Serializable data class ItemDraft(
    val printedId: String,
    val sectionCode: String,
    val level: Int? = null,
    val lang: String,
    val body: ItemBody,
    val key: AnswerKey? = null,
    val keyOrigin: String? = null,
    val explanation: List<Block> = emptyList(),
    val stimulusId: String? = null,
    val stimulusOrdinal: Int? = null,
    val tags: List<String> = emptyList(),
    val stepCount: Int? = null,
    val page: Int,
    val keyPage: Int? = null,
)

/**
 * corrections.json and corrections-private.json. A [key] is stored as COMPUTED and becomes the active key;
 * [tags] are added to item_tag.
 */
@Serializable data class CorrectionPack(val v: Int, val corrections: List<Correction>)
@Serializable data class Correction(
    val source: String,             // first 16 hex digits of the file's SHA-256
    val id: String,                 // printed number
    val key: AnswerKey? = null,
    val tags: List<String> = emptyList(),
    val status: String? = null,           // RETIRED or NEEDS_REVIEW; null leaves it to the normal rules
    val hideExplanation: Boolean = false, // the printed explanation argues for a wrong answer
    val why: String,
)
