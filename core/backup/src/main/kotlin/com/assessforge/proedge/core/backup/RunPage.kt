package com.assessforge.proedge.core.backup

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import java.io.OutputStream

/** @property right null when nothing can be right or wrong */
internal class PageRow(val cells: List<String>, val right: Boolean?)
internal class PageFacts(val title: String, val number: String, val facts: List<Pair<String, String>>, val parts: List<Pair<String, String>>, val head: List<String>, val rows: List<PageRow>)

/** One or two pages with the facts of a run, in the size of a sheet of paper (A4). */
internal class RunPage(private val words: FileWords) {
    private fun paint(size: Float, bold: Boolean = false, ink: Int = Color.BLACK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; color = ink; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL) }
    private val big = paint(18f, bold = true); private val bold = paint(10f, bold = true); private val plain = paint(10f); private val soft = paint(10f, ink = SOFT); private val line = Paint().apply { color = LINE; strokeWidth = 0.5f }

    fun write(f: PageFacts, out: OutputStream) {
        val pdf = PdfDocument()
        try { for (n in 1..pages(f)) { val page = pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, n).create()); draw(f, n, page.canvas); pdf.finishPage(page) }; pdf.writeTo(out) } finally { pdf.close() }
    }

    private fun top(f: PageFacts) = EDGE + 42f + f.facts.size * STEP + 12 + (if (f.parts.isEmpty()) 0f else f.parts.size * STEP + 30) + STEP + 6
    private fun fit(from: Float) = ((HEIGHT - EDGE - 22 - from) / STEP).toInt()
    private fun first(f: PageFacts) = fit(top(f)).coerceAtLeast(0)
    private val second = fit(EDGE + STEP + 6f)
    /** A long test would fill more than two pages. Then only the questions that were not right are listed. */
    private fun rows(f: PageFacts) = if (f.rows.size <= first(f) + second) f.rows else f.rows.filter { it.right == false }
    fun pages(f: PageFacts) = if (rows(f).size > first(f)) 2 else 1

    fun draw(f: PageFacts, page: Int, c: Canvas) {
        c.drawColor(Color.WHITE); var y = EDGE.toFloat(); val rows = rows(f)
        fun pair(a: String, b: String) { c.drawText(fit(a, soft, MIDDLE - EDGE - 8f), EDGE.toFloat(), y, soft); c.drawText(fit(b, plain, WIDTH - EDGE - MIDDLE.toFloat()), MIDDLE.toFloat(), y, plain); y += STEP }
        if (page == 1) {
            y += 12; c.drawText(fit(f.title, big, WIDTH - 2f * EDGE), EDGE.toFloat(), y, big); y += 18; c.drawText(f.number, EDGE.toFloat(), y, soft); y += 24 - 12
            y += 12; for ((a, b) in f.facts) pair(a, b.replace('\n', ' '))
            if (f.parts.isNotEmpty()) { y += 12; c.drawText(words.text(R.string.file_parts), EDGE.toFloat(), y, bold); y += 18; for ((a, b) in f.parts) pair(a, b) }
            y += 12
        }
        val here = if (page == 1) rows.take(first(f)) else rows.drop(first(f)).take(second)
        table(c, y, f.head, here)
        val note = buildList { if (rows.size < f.rows.size) add(words.text(R.string.file_missed_only)); val left = rows.size - first(f) - second; if (left > 0) add(words.text(R.string.file_more, left)) }.joinToString(" ")
        c.drawText(fit(note.ifEmpty { words.text(R.string.file_ids) }, soft, WIDTH - 2f * EDGE - 40), EDGE.toFloat(), HEIGHT - EDGE.toFloat(), soft); "$page / ${pages(f)}".let { c.drawText(it, WIDTH - EDGE - soft.measureText(it), HEIGHT - EDGE.toFloat(), soft) }
    }

    private fun table(c: Canvas, from: Float, head: List<String>, rows: List<PageRow>) {
        var y = from; fun cells(texts: List<String>, p: TextPaint) = texts.forEachIndexed { i, t -> c.drawText(fit(t, p, COLUMNS[i + 1] - COLUMNS[i] - 6f), COLUMNS[i].toFloat(), y, p) }
        if (rows.isEmpty()) return
        cells(head, bold); c.drawLine(EDGE.toFloat(), y + 5, WIDTH - EDGE.toFloat(), y + 5, line); y += STEP + 6
        for (r in rows) { cells(r.cells, plain); y += STEP }
    }
    private fun fit(t: String, p: TextPaint, width: Float) = TextUtils.ellipsize(t, p, width, TextUtils.TruncateAt.END).toString()

    companion object {
        const val WIDTH = 595; const val HEIGHT = 842; private const val EDGE = 42; private const val MIDDLE = 170; private const val STEP = 14f
        private val COLUMNS = listOf(EDGE, 74, 270, 352, 434, 506, WIDTH - EDGE)
        private val SOFT = Color.rgb(74, 83, 97); private val LINE = Color.rgb(123, 133, 148)
    }
}
