package id.psychotez.board

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject

/** A question that the app made itself. It is saved whole, because random numbers may come out differently in a later version. */
@Serializable
data class Made(
    val maker: String, val level: Int, val skill: String, val type: ItemType,
    val body: ItemBody, val key: AnswerKey,
    val shared: List<Block> = emptyList(), val why: List<Block> = emptyList(),
    /** What to do, in one sentence. */
    val task: String? = null,
    val seconds: Int,
    /** The chance to be right without thinking. */
    val guess: Double = 0.0,
)

/** Makes questions of one kind. The same level, seed and language give the same question. */
abstract class Maker(val id: String, val skill: String, val type: ItemType = ItemType.BOARD) {
    /** @param group questions with the same number stand under the same tables */
    abstract fun make(level: Int, seed: Long, lang: Lang, group: Long = seed): Made
    /** One easy question with its answer, shown before the clock starts. */
    open fun example(lang: Lang): Made = make(1, EXAMPLE, lang)

    protected fun board(level: Int, task: String?, board: Response.Play, seconds: Int, guess: Double = 0.0, stem: List<Block> = emptyList(), why: List<Block> = emptyList(), shared: List<Block> = emptyList()) =
        Made(id, level, skill, type, ItemBody(stem = stem, response = board), AnswerKey.Rules, shared, why, task, seconds, guess)

    /** @param options id to blocks, in the order on the screen */
    protected fun choice(level: Int, task: String?, stem: List<Block>, options: List<Pair<String, List<Block>>>, right: String, seconds: Int, shared: List<Block> = emptyList(), why: List<Block> = emptyList()) =
        Made(id, level, skill, type, ItemBody(stem = stem, response = Response.Choice(options.map { (o, blocks) -> Option(o, blocks) })), AnswerKey.Choice(listOf(right)), shared, why, task, seconds, 1.0 / options.size)

    private companion object { const val EXAMPLE = 20_261L }
}

object Makers {
    val all: Map<String, Maker> = listOf(
        CompareMaker, ScanMaker, TableCheckMaker, SymbolCodeMaker,
        ChartMaker, ScheduleMaker, ChainMaker, ShapeGridMaker, RuleSorterMaker, StatementMaker, RoutingMaker, LoopMaker, OperationMaker,
        SwitchMaker, DigitMaker, DotsMaker, MotionMaker,
        TilesMaker(mirror = false), TilesMaker(mirror = true), HolesMaker, SheetsMaker, PairsMaker, FaceMaker, CubeMaker,
        TriageMaker, DiaryMaker,
    ).associateBy { it.id }

    fun of(id: String): Maker = all.getValue(id)
}

internal fun <T : Any> Board<T, *>.play(task: T) = Response.Play(kind, writeTask(task))

/** The text in the language of the question. Questions use the formal "Anda". */
internal fun Lang.say(id: String, en: String) = if (this == Lang.ID) id else en
internal fun text(text: String, style: Int = 0): Block = Block.Text(listOf(Run(text, style)))
internal fun texts(vararg lines: String): List<Block> = lines.map { text(it) }
internal fun drawn(recipe: String, alt: String, params: JsonObjectBuilder.() -> Unit): Block = Block.Drawn(recipe, JsonObject(buildJsonObject(params)), alt)

/** 1.250 in Indonesian, 1,250 in English. */
internal fun Lang.number(n: Int): String = String.format(locale, "%,d", n)
/** One decimal, and none when it is zero. */
internal fun Lang.number(x: Double): String = String.format(locale, "%.1f", x).removeSuffix(DecimalFormatSymbols.getInstance(locale).decimalSeparator + "0")
internal val Lang.locale: Locale get() = if (this == Lang.ID) Locale.forLanguageTag("id-ID") else Locale.ENGLISH
