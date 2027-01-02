package id.psychotez.content.imports

/** A drawing or picture that belongs to a question. The same one always has the same [sha256]. */
sealed interface StoredFigure { val sha256: String }

/** A piece of a page that was cut out as pixels and lies in a file of the app. [showsKey]: the yellow mark on an answer is still there. */
class CutPicture(override val sha256: String, val width: Float, val height: Float, val file: String, val bytes: Int, val showsKey: Boolean = false) : StoredFigure

/** Pixels as 0xAARRGGBB, row by row from the top. */
class Raster(val width: Int, val height: Int, val pixels: IntArray) {
    operator fun get(x: Int, y: Int) = pixels[y * width + x]

    fun hash(): String {
        val bytes = ByteArray(pixels.size * 3 + 4); var i = 0
        for (v in intArrayOf(width, height)) { bytes[i++] = (v shr 8).toByte(); bytes[i++] = v.toByte() }
        for (p in pixels) { bytes[i++] = (p shr 16).toByte(); bytes[i++] = (p shr 8).toByte(); bytes[i++] = p.toByte() }
        return sha256(bytes)
    }

    /** Puts the nearest other colour of the row over every pixel of the area that [mark] picks out. */
    fun hide(area: IntArray, mark: (Int) -> Boolean): Raster {
        val out = pixels.copyOf()
        val (x0, y0, x1, y1) = area
        for (y in y0.coerceAtLeast(0) until y1.coerceAtMost(height)) {
            // A mark has soft edges, so its neighbours go with it.
            val from = x0.coerceAtLeast(0); val to = x1.coerceAtMost(width)
            val marked = BooleanArray(width)
            for (x in from until to) if (mark(this[x, y])) for (n in x - EDGE..x + EDGE) if (n in from until to) marked[n] = true
            for (x in from until to) if (marked[x]) {
                val left = (x downTo 0).firstOrNull { !marked[it] }; val right = (x until width).firstOrNull { !marked[it] }
                val nearest = when { left == null -> right; right == null -> left; x - left <= right - x -> left; else -> right } ?: continue
                out[y * width + x] = this[nearest, y]
            }
        }
        return Raster(width, height, out)
    }

    /** Cuts white edges off and leaves a little room. */
    fun trimmed(): Raster {
        fun Int.white() = (this shr 16 and 255) > 250 && (this shr 8 and 255) > 250 && (this and 255) > 250
        val rows = (0 until height).filter { y -> (0 until width).any { !this[it, y].white() } }
        val cols = (0 until width).filter { x -> (0 until height).any { !this[x, it].white() } }
        if (rows.isEmpty() || cols.isEmpty()) return this
        val x0 = (cols.first() - ROOM).coerceAtLeast(0); val x1 = (cols.last() + ROOM + 1).coerceAtMost(width)
        val y0 = (rows.first() - ROOM).coerceAtLeast(0); val y1 = (rows.last() + ROOM + 1).coerceAtMost(height)
        return Raster(x1 - x0, y1 - y0, IntArray((x1 - x0) * (y1 - y0)) { i -> this[x0 + i % (x1 - x0), y0 + i / (x1 - x0)] })
    }

    private companion object { const val EDGE = 2; const val ROOM = 8 }
}

/** A rectangle on a page in points, counted from the bottom left corner. */
class Area(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    fun meets(ax0: Float, ay0: Float, ax1: Float, ay1: Float) = ax0 < x1 && ax1 > x0 && ay0 < y1 && ay1 > y0
}

/** Marks that somebody made on a page: yellow behind an answer, green ticks and red notes. A picture that shows them gives the answer away. */
object Marks {
    const val YELLOW = 0xFFFF00
    private fun Int.r() = this shr 16 and 255
    private fun Int.g() = this shr 8 and 255
    private fun Int.b() = this and 255
    fun isYellow(c: Int) = c.r() > 240 && c.g() > 240 && c.b() < 60
    fun isRed(c: Int) = c.r() > 200 && c.g() < 130 && c.b() < 130
    fun isTickGreen(c: Int) = c.g() > 130 && c.g() - c.r() > 60 && c.g() - c.b() > 30

    /** Pixels of a highlighter that nothing could hide. */
    fun showsYellow(raster: Raster) = raster.pixels.count { it and 0xFFFFFF == YELLOW } > FEW

    private const val FEW = 20

    /** Drawn by hand over a picture: small, filled or outlined in one strong green. */
    fun ticks(page: PdfPage): List<PdfPath> = page.paths.filter { p -> p.x1 - p.x0 in 8f..45f && p.y1 - p.y0 in 8f..45f && listOf(p.fill, p.stroke).any { it >= 0 && isTickGreen(it) } }

    /** @param scale pixels per point */
    fun clean(raster: Raster, page: PdfPage, area: Area, scale: Float): Raster {
        fun box(x0: Float, y0: Float, x1: Float, y1: Float) = intArrayOf(((x0 - area.x0) * scale).toInt() - 6, ((area.y1 - y1) * scale).toInt() - 6, ((x1 - area.x0) * scale).toInt() + 7, ((area.y1 - y0) * scale).toInt() + 7)
        var out = raster
        for (p in page.paths) if (p.fill == YELLOW && area.meets(p.x0, p.y0, p.x1, p.y1)) out = out.hide(box(p.x0, p.y0, p.x1, p.y1), ::isYellow)
        for (p in ticks(page)) if (area.meets(p.x0, p.y0, p.x1, p.y1)) out = out.hide(box(p.x0, p.y0, p.x1, p.y1), ::isTickGreen)
        for (c in page.chars) if (c.visible && isRed(c.color) && area.meets(c.x0, c.y0, c.x1, c.y1)) out = out.hide(box(c.x0, c.y0, c.x1, c.y1), ::isRed)
        return out
    }
}
