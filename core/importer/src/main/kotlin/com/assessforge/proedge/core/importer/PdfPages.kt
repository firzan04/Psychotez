package com.assessforge.proedge.core.importer

import com.assessforge.proedge.core.nativeai.RawPdfPage
import id.psychotez.content.imports.PdfChar
import id.psychotez.content.imports.PdfImage
import id.psychotez.content.imports.PdfPage
import id.psychotez.content.imports.PdfPath

/** Unpacks the arrays of the native layer into what the parser reads. [index] counts from 0, page numbers from 1. */
internal fun RawPdfPage.unpack(index: Int): PdfPage = PdfPage(
    number = index + 1, width = width, height = height,
    chars = (0 until chars.size / 4).mapNotNull { i ->
        // The letters of Word's formulas come in two halves with one place.
        if (i > 0 && isPair(chars[i * 4 - 4], chars[i * 4])) return@mapNotNull null
        val p = i * 7
        PdfChar(
            if (i + 1 < chars.size / 4 && isPair(chars[i * 4], chars[i * 4 + 4])) Character.toCodePoint(chars[i * 4].toChar(), chars[i * 4 + 4].toChar()) else chars[i * 4],
            places[p], places[p + 1], places[p + 2], places[p + 3], places[p + 4], places[p + 5], places[p + 6],
            fonts[chars[i * 4 + 1]], generated = chars[i * 4 + 3] == 1, color = chars[i * 4 + 2],
        )
    },
    paths = List(pathInts.size / 4) { i ->
        val p = i * 7
        val first = pathInts[i * 4 + 2]
        val end = first + pathInts[i * 4 + 3]
        PdfPath(
            pathFloats[p], pathFloats[p + 1], pathFloats[p + 2], pathFloats[p + 3], fill = pathInts[i * 4], stroke = pathInts[i * 4 + 1],
            width = pathFloats[p + 4], dash = pathFloats[p + 5], gap = pathFloats[p + 6],
            types = segmentTypes.copyOfRange(first, end), points = segmentPoints.copyOfRange(first * 2, end * 2),
        )
    },
    images = List(images.size / 6) { i ->
        val p = i * 6
        PdfImage(images[p], images[p + 1], images[p + 2], images[p + 3], images[p + 4].toInt(), images[p + 5].toInt())
    },
)

private fun isPair(high: Int, low: Int) = high in 0xD800..0xDBFF && low in 0xDC00..0xDFFF
