package com.assessforge.proedge.core.nativeai

import java.io.IOException

/** The file is not a PDF, is damaged, or needs a password. */
class PdfOpenException(val needsPassword: Boolean) : IOException(if (needsPassword) "the PDF needs a password" else "not a readable PDF")

/**
 * One page as PDFium sees it, packed into arrays, because one call per character would take minutes for a book.
 * All places are in points, counted from the bottom left corner of the page.
 *
 * @property chars four numbers per character: code point, index into [fonts], colour as RRGGBB, 1 when PDFium added it (a space or line end)
 * @property places seven numbers per character: left, bottom, right, top, origin x, origin y, font size
 * @property pathInts four numbers per drawing: fill colour or -1, line colour or -1, first segment, number of segments
 * @property pathFloats seven numbers per drawing: left, bottom, right, top, line width, length of a dash (0 for a full line), gap between dashes
 * @property segmentTypes 0 line, 1 point of a curve, 2 move; plus 4 when the segment closes its figure
 * @property segmentPoints x and y per segment
 * @property images six numbers per picture: left, bottom, right, top, pixels wide, pixels high
 */
class RawPdfPage(
    val width: Float,
    val height: Float,
    val chars: IntArray,
    val places: FloatArray,
    val fonts: List<String>,
    val pathInts: IntArray,
    val pathFloats: FloatArray,
    val segmentTypes: ByteArray,
    val segmentPoints: FloatArray,
    val images: FloatArray,
)

/** An open PDF. Android's own reader gives no places of characters before Android 15, so the app brings PDFium. */
class PdfReader private constructor(pointer: Long) : NativeHandle(pointer) {
    val pageCount: Int = nativePageCount(pointer)

    /** @param index counts from 0 */
    fun read(index: Int): RawPdfPage = use { pointer ->
        val parts = checkNotNull(nativeRead(pointer, index)) { "page ${index + 1} cannot be read" }
        val size = parts[0] as FloatArray
        RawPdfPage(
            size[0], size[1], parts[1] as IntArray, parts[2] as FloatArray,
            (parts[3] as ByteArray).decodeToString().split('\n'),
            parts[4] as IntArray, parts[5] as FloatArray, parts[6] as ByteArray, parts[7] as FloatArray, parts[8] as FloatArray,
        )
    }

    /** Draws a rectangle of the page, given in pixels of the whole page at [scale] pixels per point. Returns ARGB pixels. */
    fun render(index: Int, scale: Float, left: Int, top: Int, width: Int, height: Int): IntArray =
        use { pointer -> checkNotNull(nativeRender(pointer, index, scale, left, top, width, height)) }

    override fun release(pointer: Long) = nativeClose(pointer)

    companion object {
        private const val NEEDS_PASSWORD = -4L

        init { System.loadLibrary("assessforge_pdf") }

        /** @throws PdfOpenException when PDFium cannot open the file */
        fun open(path: String, password: String? = null): PdfReader {
            val pointer = nativeOpen(path.encodeToByteArray(), password?.encodeToByteArray())
            if (pointer in -100..0) throw PdfOpenException(needsPassword = pointer == NEEDS_PASSWORD)
            return PdfReader(pointer)
        }

        @JvmStatic private external fun nativeOpen(path: ByteArray, password: ByteArray?): Long
        @JvmStatic private external fun nativePageCount(document: Long): Int
        @JvmStatic private external fun nativeRead(document: Long, index: Int): Array<Any>?
        @JvmStatic private external fun nativeRender(document: Long, index: Int, scale: Float, left: Int, top: Int, width: Int, height: Int): IntArray?
        @JvmStatic private external fun nativeClose(document: Long)
    }
}
