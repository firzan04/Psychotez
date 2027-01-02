package com.assessforge.proedge.core.importer

import id.psychotez.content.imports.Raster

/** What a machine read on a page. [confidence] goes from 0 to 1. */
class ReadText(val text: String, val confidence: Float) { val words get() = text.split(' ', '\n').count { it.isNotEmpty() } }

/** Reads letters from pictures. One object serves one job, from one thread. */
interface PageOcr : AutoCloseable {
    /** @param dpi dots per inch of the picture */
    fun read(picture: Raster, dpi: Int): ReadText
}
