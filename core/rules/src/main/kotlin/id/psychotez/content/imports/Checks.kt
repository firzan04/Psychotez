package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Correction
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Response
import id.psychotez.content.model.Severity
import id.psychotez.content.model.Usage

fun itemType(response: Response, usage: Usage, key: AnswerKey?): ItemType = when (response) {
    is Response.Choice -> if (usage == Usage.INSTRUMENT && response.max == 1) ItemType.FORCED_CHOICE else if (response.max == 1) ItemType.SINGLE_CHOICE else ItemType.MULTI_CHOICE
    is Response.Fields -> response.fields.singleOrNull()?.let { f -> if (f.kind == FieldKind.WORDS) ItemType.TEXT else if (f.kind == FieldKind.CHOICE) ItemType.FIELDS else ItemType.NUMERIC } ?: ItemType.FIELDS
    is Response.Solutions -> ItemType.SOLUTION_SET
    is Response.Cells -> ItemType.CELL_SELECT
    is Response.Pairs -> ItemType.PAIRING
    is Response.Order -> ItemType.SEQUENCE
    is Response.Matrix -> if (key is AnswerKey.Ratings) ItemType.RATING else if (usage == Usage.INSTRUMENT && response.rows.size == 1) ItemType.LIKERT else ItemType.MATRIX
    is Response.Cloze -> ItemType.CLOZE
    is Response.QSort -> ItemType.Q_SORT
    is Response.Free -> ItemType.PROMPT
    is Response.Play -> ItemType.BOARD
}

/** Options to guess from, or 0 for an answer that has to be written. */
val Response.optionCount: Int get() = (this as? Response.Choice)?.options?.size ?: 0

val IssueCode.severity: Severity
    get() = when (this) {
        IssueCode.ORPHAN_LINE, IssueCode.EXPLANATION_MISSING -> Severity.INFO
        IssueCode.OPTIONS_EQUAL, IssueCode.KEY_MISSING, IssueCode.KEY_MISMATCH, IssueCode.LEVEL_MISMATCH, IssueCode.TABLE_GAP, IssueCode.BLANK_COUNT, IssueCode.BAD_CHARACTER,
        IssueCode.SAME_TEXT_DIFFERENT_KEY, IssueCode.SECTION_COUNT, IssueCode.OCR_LOW -> Severity.WARN
        else -> Severity.ERROR
    }

/** A question with one of these faults is not saved as a question. It waits with the job. */
private val BLOCKING = setOf(IssueCode.EMPTY_STEM, IssueCode.OPTION_COUNT, IssueCode.REPEATED_ID, IssueCode.PERSONAL_DETAIL)
/** What no look at the question can settle. */
private val STUBBORN = setOf(IssueCode.KEY_NOT_AN_OPTION, IssueCode.CROP_SHOWS_KEY, IssueCode.STIMULUS_BROKEN)
private val HARMLESS = setOf(IssueCode.KEY_MISSING, IssueCode.EXPLANATION_MISSING, IssueCode.ORPHAN_LINE)

/** What one file allows. */
class CheckRules(val options: IntRange, val figuresExpected: Boolean = false, val privateWords: Set<String> = emptySet(), val firstReview: Boolean = false)

/**
 * A question after all checks.
 * @property status null: the question is blocked and stays with the import job
 */
class CheckedDraft(val draft: Draft, val usage: Usage, val type: ItemType, val keys: Map<KeyOrigin, AnswerKey>, val issues: Set<IssueCode>, val status: ItemStatus?, val reason: String?) {
    val activeKey: KeyOrigin? get() = keys.keys.minOrNull()?.takeIf { status != ItemStatus.UNKEYED }
}

/** @param forced the status that a correction asks for, and [why]. [Correction.CHECKED] lets the question go without another look */
fun check(draft: Draft, usage: Usage, rules: CheckRules, forced: String? = null, why: String? = null): CheckedDraft {
    val item = draft.item; val body = item.body; val issues = LinkedHashSet(draft.issues)
    val texts = body.plainText
    if ((body.stem.isEmpty() && usage != Usage.INSTRUMENT) || (texts.isBlank() && body.figureHash() == null)) issues += IssueCode.EMPTY_STEM
    val response = body.response
    if (response is Response.Choice) {
        val allowed = if (response.max > 1) 2..9 else rules.options
        if (response.options.size !in allowed) issues += IssueCode.OPTION_COUNT
        val seen = response.options.map { o -> o.blocks.plainText().trim() + "\u001F" + o.blocks.filter { it is Block.Figure } .joinToString { (it as Block.Figure).asset } }
        if (seen.any { it == "\u001F" }) issues += IssueCode.OPTION_EMPTY
        if (seen.toSet().size < seen.size) issues += IssueCode.OPTIONS_EQUAL
    }
    // Puzzles with ruled boxes leave some of them empty on purpose. A table with a header does not.
    if (body.stem.any { b -> b is Block.Table && (if (b.header.isEmpty()) b.rows.all { r -> r.all(String::isBlank) } else b.rows.any { r -> r.any(String::isBlank) }) }) issues += IssueCode.TABLE_GAP
    if (response is Response.Cloze && body.stem.plainText().windowedBlanks() != response.blanks.size) issues += IssueCode.BLANK_COUNT
    if (rules.figuresExpected && body.figureHash() == null) issues += IssueCode.FIGURE_MISSING
    if (draft.figures.values.any { it is CutPicture && it.showsKey }) issues += IssueCode.CROP_SHOWS_KEY
    if (texts.any { it == '\uFFFD' || it in '\uE000'..'\uF8FF' || (it.isISOControl() && it != '\n' && it != '\t') }) issues += IssueCode.BAD_CHARACTER
    if (rules.privateWords.isNotEmpty()) {
        val words = Regex("\\p{L}+").findAll((texts + "\n" + item.explanation.plainText()).lowercase()).map { it.value }.toSet()
        if (rules.privateWords.any { it in words }) issues += IssueCode.PERSONAL_DETAIL
    }
    val keys = LinkedHashMap<KeyOrigin, AnswerKey>()
    draft.computed?.let { keys[KeyOrigin.COMPUTED] = it }
    item.key?.let { keys[item.keyOrigin?.let(KeyOrigin::valueOf) ?: KeyOrigin.PRINTED] = it }
    if (usage == Usage.PRACTICE) {
        if (keys.isEmpty()) issues += IssueCode.KEY_MISSING else if (item.explanation.isEmpty()) issues += IssueCode.EXPLANATION_MISSING
        // The printed key may name fewer tiles than the corrected question asks for.
        if (keys.minByOrNull { it.key }?.value?.fits(body) == false) issues += IssueCode.KEY_NOT_AN_OPTION
        if (draft.computed != null && item.key != null && draft.computed != item.key) issues += IssueCode.KEY_MISMATCH
    }
    val settled = if (draft.computed != null) issues - IssueCode.KEY_MISMATCH else issues
    val checked = forced == Correction.CHECKED
    val doubts = settled.filter { it !in HARMLESS && (!checked || it in STUBBORN) }
    val status = when {
        issues.any { it in BLOCKING } -> null
        draft.retired != null -> ItemStatus.RETIRED
        forced != null && !checked -> ItemStatus.valueOf(forced)
        doubts.isNotEmpty() -> ItemStatus.NEEDS_REVIEW
        usage != Usage.PRACTICE -> if (rules.firstReview && !checked) ItemStatus.NEEDS_REVIEW else ItemStatus.ACTIVE
        keys.isEmpty() -> ItemStatus.UNKEYED
        checked -> ItemStatus.ACTIVE
        rules.firstReview || keys.keys.min() > KeyOrigin.PRINTED -> ItemStatus.NEEDS_REVIEW
        else -> ItemStatus.ACTIVE
    }
    val reason = when {
        status == null || status == ItemStatus.ACTIVE -> null
        status == ItemStatus.UNKEYED -> IssueCode.KEY_MISSING.name
        draft.retired != null -> draft.retired
        forced != null && !checked -> why
        else -> doubts.firstOrNull()?.name ?: if (keys.isNotEmpty() && keys.keys.min() > KeyOrigin.PRINTED) "CONFIRM_KEY" else "FIRST_IMPORT"
    }
    return CheckedDraft(draft, usage, itemType(response, usage, item.key), keys, issues, status, reason)
}

private fun String.windowedBlanks() = Regex("____").findAll(this).count()

/** Whether the key names only options, cells or fields that the question has. */
fun AnswerKey.fits(body: ItemBody): Boolean {
    val r = body.response
    return when (this) {
        is AnswerKey.Choice -> r is Response.Choice && all.all { a -> a.isNotEmpty() && a.toSet().size == a.size && a.size in r.min..r.max && r.options.map { it.id }.containsAll(a) } && all.map { it.toSet() }.toSet().size == all.size
        is AnswerKey.Fields -> r is Response.Fields && values.keys == r.fields.map { it.id }.toSet() && r.fields.all { f -> f.kind != FieldKind.CHOICE || values.getValue(f.id).all { it in f.choices } }
        is AnswerKey.Equations -> {
            val names = when (r) { is Response.Solutions -> r.names.toSet(); is Response.Fields -> r.fields.map { it.id }.toSet(); else -> emptySet() }
            val parsed = equations.map { Equation.parse(it) }
            printed.isNotEmpty() && parsed.isNotEmpty() && parsed.all { it != null && names.containsAll(it.names) } && printed.all { p -> parsed.all { it!!.holds(p) } }
        }
        is AnswerKey.Cells -> r is Response.Cells && (r.orNone || ids.isNotEmpty()) && (r.exactly == null || r.exactly == ids.toSet().size) && also.none { it in ids } && (ids + also).all { id ->
            val (row, col) = Regex("^r(\\d+)c(\\d+)$").find(id)?.destructured ?: return false
            row.toInt() in 1..r.rows && col.toInt() in 1..r.cols
        }
        is AnswerKey.Pairs -> r is Response.Pairs && pairs.size == r.pairCount && pairs.flatten().let { p -> p.toSet().size == p.size && r.members.map { it.id }.containsAll(p) }
        is AnswerKey.Order -> r is Response.Order && ids.sorted() == r.members.map { it.id }.sorted()
        is AnswerKey.Matrix -> r is Response.Matrix && columnByRow.keys == r.rows.map { it.id }.toSet() && r.columns.map { it.id }.containsAll(columnByRow.values)
        is AnswerKey.Cloze -> r is Response.Cloze && ids.size == r.blanks.size && ids.withIndex().all { (i, id) -> r.blanks[i].any { it.id == id } }
        is AnswerKey.Ratings -> r is Response.Matrix && byRow.keys == r.rows.map { it.id }.toSet() && r.columns.map { it.id }.containsAll(byRow.values.map { it.toString() })
        is AnswerKey.Rules -> r is Response.Play
        is AnswerKey.Scales -> true
    }
}
