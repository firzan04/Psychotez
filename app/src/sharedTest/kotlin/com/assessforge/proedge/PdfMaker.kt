package com.assessforge.proedge

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.DeflaterOutputStream

/** Writes small PDF files, so that no real one has to lie in the repository. */
class PdfMaker {
    private class Page(val text: String, val gray: ByteArray?, val width: Int, val height: Int)
    private val pages = ArrayList<Page>()

    /** Lines of text from the top. A line in two stars is bold. */
    fun page(lines: List<String>, size: Int = 11, step: Int = 15) = apply {
        val out = StringBuilder("BT\n"); var y = 800
        for (line in lines) {
            val bold = line.startsWith("*") && line.endsWith("*")
            out.append("/F${if (bold) 2 else 1} $size Tf 1 0 0 1 40 $y Tm (").append(line.trim('*').replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")).append(") Tj\n"); y -= step
        }
        pages += Page(out.append("ET").toString(), null, 0, 0)
    }

    /** A page that is one gray picture, as from a scanner. */
    fun scan(gray: ByteArray, width: Int) = apply { pages += Page("595 0 0 842 0 0 cm /I Do", gray, width, gray.size / width) }

    fun write(file: File) = file.apply {
        val out = ByteArrayOutputStream(); val places = ArrayList<Int>()
        fun put(text: String) = out.write(text.toByteArray(LATIN))
        fun begin() { places += out.size(); put("${places.size} 0 obj\n") }
        fun stream(head: String, data: ByteArray) {
            val packed = ByteArrayOutputStream().also { b -> DeflaterOutputStream(b).use { it.write(data) } }.toByteArray()
            begin(); put("<<$head/Filter/FlateDecode/Length ${packed.size}>>stream\n"); out.write(packed); put("\nendstream endobj\n")
        }
        put("%PDF-1.4\n")
        begin(); put("<</Type/Catalog/Pages 2 0 R>>endobj\n")
        begin(); put("<</Type/Pages/Count ${pages.size}/Kids[${pages.indices.joinToString(" ") { "${5 + it * 3} 0 R" }}]>>endobj\n")
        for (name in listOf("Helvetica", "Helvetica-Bold")) { begin(); put("<</Type/Font/Subtype/Type1/BaseFont/$name/Encoding/WinAnsiEncoding>>endobj\n") }
        for (page in pages) {
            begin(); val n = places.size
            put("<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents ${n + 1} 0 R/Resources<</Font<</F1 3 0 R/F2 4 0 R>>${if (page.gray != null) "/XObject<</I ${n + 2} 0 R>>" else ""}>>>>endobj\n")
            stream("", page.text.toByteArray(LATIN))
            if (page.gray != null) stream("/Type/XObject/Subtype/Image/Width ${page.width}/Height ${page.height}/ColorSpace/DeviceGray/BitsPerComponent 8", page.gray)
            else { begin(); put("null endobj\n") }
        }
        val table = out.size()
        put("xref\n0 ${places.size + 1}\n0000000000 65535 f \n"); for (place in places) put("%010d 00000 n \n".format(place))
        put("trailer<</Size ${places.size + 1}/Root 1 0 R>>\nstartxref\n$table\n%%EOF")
        writeBytes(out.toByteArray())
    }

    private companion object { val LATIN: java.nio.charset.Charset = charset("windows-1252") }
}
