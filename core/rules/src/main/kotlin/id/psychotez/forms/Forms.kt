package id.psychotez.forms

import id.psychotez.pack.Both
import kotlinx.serialization.Serializable

@Serializable enum class FieldType { TEXT, LONG_TEXT, CHOICE, DATE, FILE, YES_NO, CONSENT }
@Serializable enum class PageKind { FORM, UPLOAD, REVIEW, SCORECARD }

/**
 * One field of a form.
 * @property fill what stands in it at the start. The person is invented
 * @property truth what the CV really says, when the system has read it wrong
 * @property stops answers that end the application at once, by place. For YES_NO, 0 is yes and 1 is no
 * @property points points for each answer
 */
@Serializable data class FormField(
    val id: String, val label: Both, val type: FieldType = FieldType.TEXT, val required: Boolean = false, val max: Int? = null,
    val options: List<Both> = emptyList(), val fill: String = "", val truth: String? = null,
    val stops: List<Int> = emptyList(), val points: List<Int> = emptyList(), val hint: Both? = null,
)
@Serializable data class FormPage(val id: String, val title: Both, val kind: PageKind = PageKind.FORM, val text: Both? = null, val fields: List<FormField> = emptyList())
@Serializable data class FormJob(val title: Both, val company: String, val advert: Both, val words: List<Both>)
/** @property need the points that the screening asks for */
@Serializable data class FormSystem(val id: String, val v: Int = 1, val style: String, val teaches: Both, val job: FormJob, val pages: List<FormPage>, val need: Int? = null, val check: Both, val cv: Both)
@Serializable data class FormsFile(val v: Int, val systems: List<FormSystem>)

enum class FieldError { MISSING, TOO_LONG, DATE }

private val DATE = Regex("^(0[1-9]|[12]\\d|3[01])/(0[1-9]|1[0-2])/(19|20)\\d\\d$")

fun FormField.error(value: String): FieldError? = when {
    value.isBlank() || (type == FieldType.CONSENT && value != "true") -> if (required) FieldError.MISSING else null
    max != null && value.length > max -> FieldError.TOO_LONG
    type == FieldType.DATE && !DATE.matches(value) -> FieldError.DATE
    else -> null
}
fun FormPage.errors(values: Map<String, String>): Map<String, FieldError> = fields.mapNotNull { f -> f.error(values[f.id] ?: f.fill)?.let { f.id to it } }.toMap()

/** What the employer's side of the system shows. */
data class FormOutcome(val passed: Boolean, val stoppedBy: List<FormField>, val points: Int?, val need: Int?, val wrong: List<FormField>)

fun FormSystem.outcome(values: Map<String, String>): FormOutcome {
    val fields = pages.flatMap { it.fields }; fun chosen(f: FormField) = (values[f.id] ?: f.fill).toIntOrNull()
    val stopped = fields.filter { f -> chosen(f)?.let { it in f.stops } == true }; val rated = fields.filter { it.points.isNotEmpty() }
    val points = if (rated.isEmpty()) null else rated.sumOf { f -> chosen(f)?.let { f.points.getOrNull(it) } ?: 0 }
    return FormOutcome(stopped.isEmpty() && (need == null || (points ?: 0) >= need), stopped, points, need, fields.filter { it.truth != null && (values[it.id] ?: it.fill).trim() != it.truth })
}

/** Six things that such systems trip over in a CV. Hints, no score. */
data class CvCheck(val contact: Boolean, val datesWithoutMonth: List<String>, val headings: List<String>, val tableSigns: Boolean, val words: Int, val missing: List<String>) {
    val rightLength get() = words in 300..1_000
}

object CvChecker {
    private val MAIL = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+"); private val PHONE = Regex("(\\+?\\d[\\d ()-]{7,}\\d)"); private val YEAR = Regex("\\b(19|20)\\d\\d\\b")
    private val MONTH = Regex("(?i)\\b(jan|feb|mar|apr|mei|may|jun|jul|agu|aug|sep|okt|oct|nov|des|dec)[a-z]*\\.?\\s*$|\\b(0?[1-9]|1[0-2])\\s*[/.-]\\s*$")
    private val HEADINGS = mapOf(
        "experience" to listOf("pengalaman", "pengalaman kerja", "riwayat pekerjaan", "experience", "work experience", "employment history", "professional experience"),
        "education" to listOf("pendidikan", "riwayat pendidikan", "education"),
        "skills" to listOf("keahlian", "keterampilan", "kemampuan", "skills", "technical skills"),
    )

    /** @param words of the job advert that a reader would look for */
    fun check(text: String, words: List<String>): CvCheck {
        val lines = text.lines(); fun heading(line: String) = line.trim().trimEnd(':').lowercase()
        val found = HEADINGS.filterValues { names -> lines.any { heading(it) in names } }.keys.toList()
        val from = lines.indexOfFirst { heading(it) in HEADINGS.getValue("experience") }; val others = HEADINGS.filterKeys { it != "experience" }.values.flatten()
        val jobs = if (from < 0) emptyList() else lines.drop(from + 1).takeWhile { heading(it) !in others }
        val bare = jobs.filter { line -> YEAR.findAll(line).any { !MONTH.containsMatchIn(line.substring(0, it.range.first)) } }
        val low = text.lowercase()
        return CvCheck(
            contact = lines.any { MAIL.containsMatchIn(it) } && lines.any { PHONE.containsMatchIn(it) && !it.contains(Regex("(19|20)\\d\\d\\s*[-\u2013]\\s*(19|20)\\d\\d")) },
            datesWithoutMonth = bare.map { it.trim() }, headings = found, tableSigns = lines.any { l -> '|' in l || '\t' in l.trim() || Regex("[\u2500-\u257F]").containsMatchIn(l) },
            words = Regex("\\S+").findAll(text).count(), missing = words.filter { it.lowercase() !in low },
        )
    }
}
