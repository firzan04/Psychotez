package id.psychotez.code

enum class CodeColour { KEYWORD, TEXT, COMMENT, NUMBER }
data class ColouredPart(val from: Int, val to: Int, val colour: CodeColour)

/** Finds keywords, strings, comments and numbers. Good enough for reading, for all languages of the app. */
object CodeColours {
    private val SQL = "select from where group by order having join left inner outer on as and or not null is in between like case when then else end insert into values update set delete create table primary key integer text real distinct limit offset union all exists with recursive over partition desc asc count sum avg min max".split(" ").toSet()
    private val CODE = ("function return const let var if else for while do of in new class extends this null undefined true false break continue switch case default try catch finally throw typeof async await " +
        "def elif pass lambda import from as with not and or is None True False print range len yield global del raise except " +
        "int long double float char boolean bool void public private static final string String auto using namespace std include vector map func package type struct interface go chan defer nil number any").split(" ").toSet()

    fun of(text: String, language: String): List<ColouredPart> {
        val sql = language.equals("sql", true); val python = language.equals("python", true); val out = ArrayList<ColouredPart>(); var i = 0
        fun line() = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        while (i < text.length) {
            val c = text[i]; val from = i
            when {
                (sql && text.startsWith("--", i)) || (!sql && !python && text.startsWith("//", i)) || (python && c == '#') -> { i = line(); out += ColouredPart(from, i, CodeColour.COMMENT) }
                !python && text.startsWith("/*", i) -> { i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }; out += ColouredPart(from, i, CodeColour.COMMENT) }
                c == '\'' || c == '"' || (c == '`' && !sql) -> { i++; while (i < text.length && text[i] != c && (c == '`' || text[i] != '\n')) { if (text[i] == '\\' && !sql) i++; i++ }; i = (i + 1).coerceAtMost(text.length); out += ColouredPart(from, i, CodeColour.TEXT) }
                c.isDigit() -> { while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '.')) i++; out += ColouredPart(from, i, CodeColour.NUMBER) }
                c.isLetter() || c == '_' -> { while (i < text.length && (text[i].isLetterOrDigit() || text[i] == '_')) i++; val word = text.substring(from, i); if (if (sql) word.lowercase() in SQL else word in CODE) out += ColouredPart(from, i, CodeColour.KEYWORD) }
                else -> i++
            }
        }
        return out
    }

    /** What a new line starts with: the spaces of the line before, and two more after an opening bracket or a colon. */
    fun indent(before: String): String {
        val line = before.substringAfterLast('\n'); val spaces = line.takeWhile { it == ' ' }; val last = line.trimEnd().lastOrNull()
        return if (last == '{' || last == '(' || last == '[' || last == ':') "$spaces  " else spaces
    }
}
