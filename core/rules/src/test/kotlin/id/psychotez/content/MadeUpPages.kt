package id.psychotez.content

import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.PdfChar
import id.psychotez.content.imports.PdfPage
import id.psychotez.content.imports.PdfPath
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Run

/** Pages as PDFium would describe them. Every question in the tests is invented. */
class PageMaker(private val number: Int = 1, private val width: Float = 600f) {
    private val chars = ArrayList<PdfChar>(); private val paths = ArrayList<PdfPath>()

    private fun put(text: String, x: Float, y: Float, size: Float, bold: Boolean): Float {
        var at = x
        for (c in text) { val w = if (c == '\u0002') 0f else size * WIDE; chars += PdfChar(c.code, at, y - size * 0.2f, at + w, y + size * 0.7f, at, y, size, if (bold) "ABC+LMRoman10-Bold" else "ABC+LMRoman10-Regular", generated = false); at += w }
        return at
    }
    /** A line of text. Parts between two stars are bold, and "^" raises the next letter. */
    fun line(text: String, x: Float, y: Float, size: Float = 10f) = apply {
        var at = x; var bold = false; var raised = false
        for (c in text) when {
            c == '*' -> bold = !bold
            c == '^' -> raised = true
            raised -> { at = put(c.toString(), at, y + 4, size * 0.7f, bold); raised = false }
            else -> at = put(c.toString(), at, y, size, bold)
        }
        chars += PdfChar(13, at, y, at, y, at, y, size, "", true); chars += PdfChar(10, at, y, at, y, at, y, size, "", true)
    }
    /** Texts at given places on one line, as in the row of a table. */
    fun cells(y: Float, vararg cells: Pair<Float, String>, size: Float = 10f) = apply {
        for ((x, text) in cells) put(text, x, y, size, false)
        chars += PdfChar(10, 0f, y, 0f, y, 0f, y, size, "", true)
    }
    fun rule(x0: Float, x1: Float, y: Float) = apply { paths += PdfPath(x0, y, x1, y + 0.4f, stroke = 0, width = 0.4f) }
    fun path(p: PdfPath) = apply { paths += p }
    fun page() = PdfPage(number, width, chars, paths)

    companion object { const val WIDE = 0.5f }
}

class MadeUpFile(private vararg val pages: PdfPage) : PageSource {
    override val pageCount get() = pages.size
    override fun page(number: Int) = pages[number - 1]
}

fun words(text: String) = listOf<Block>(Block.Text(listOf(Run(text))))
fun options(vararg texts: String) = texts.mapIndexed { i, t -> Option(('A' + i).toString(), words(t)) }
fun labels(vararg names: String) = names.map { Label(it, it) }
fun field(id: String, kind: FieldKind = FieldKind.INTEGER, vararg choices: String) = Field(id, id, kind, choices.toList())
