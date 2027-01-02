package id.psychotez.content.imports

/** Rules for books that are only searched, never asked: which pages are pictures, and how well a machine must read them. */
object Books {
    const val PROFILE = "reference"
    const val VERSION = 1
    private const val FEW_CHARACTERS = 20
    /** Some books are slides that cover less than half of a page. */
    private const val LARGE_PART = 0.25f
    const val GOOD = 0.80f
    const val READABLE = 0.60f
    /** A page with fewer words tells nothing about the quality of the scan. */
    const val FEW_WORDS = 8
    const val SAMPLES = 10

    /** A large picture and no text to take. */
    fun isScanned(page: PdfPage): Boolean = page.chars.count { it.visible } < FEW_CHARACTERS && scan(page) != null

    private fun scan(page: PdfPage): PdfImage? = page.images.maxByOrNull { it.area }?.takeIf { it.area >= LARGE_PART * page.width * page.height }
    private val PdfImage.area get() = (x1 - x0) * (y1 - y0)

    /** Dots per inch of the picture on the page. */
    fun resolution(page: PdfPage): Float = scan(page)?.let { it.pixelWidth / (it.x1 - it.x0) * 72 } ?: 0f

    /** The part of the page to read. */
    fun area(page: PdfPage): Area = scan(page)?.let { Area(maxOf(it.x0, 0f), maxOf(it.y0, 0f), minOf(it.x1, page.width), minOf(it.y1, page.height)) } ?: Area(0f, 0f, page.width, page.height)

    /** Twice the picture's own resolution, because letters of 20 to 40 pixels are read best, but never more than the phone can hold. */
    fun readingResolution(page: PdfPage): Float = (resolution(page) * 2).coerceIn(150f, 300f)

    /** Pages spread over the whole book. Covers and contents pages at the front mislead. */
    fun sample(pages: Int): List<Int> = if (pages <= SAMPLES) (1..pages).toList() else List(SAMPLES) { ((it + 0.5) * pages / SAMPLES).toInt() + 1 }

    /** The text of a page as a person reads it, with words that were cut at a line end put together. */
    fun text(page: PdfPage): String {
        val out = StringBuilder()
        for (line in buildLines(page, 0f, page.height, columns = 1)) {
            if (out.isNotEmpty() && out.last() == SOFT) out.setLength(out.length - 1) else if (out.isNotEmpty()) out.append('\n')
            out.append(line.text.trim())
        }
        return tidy(out.toString())
    }

    /** Without characters that nobody can search for. */
    fun tidy(text: String): String = text.filter { it == '\n' || it == '\t' || !it.isISOControl() }.replace(CUT_WORD, "$1$2\n").replace(SPACES, " ").trim()

    private val CUT_WORD = Regex("(\\p{Ll})-\\n(\\p{Ll}+[.,;:]?) ?")
    private val SPACES = Regex("[ \\t]+")
}
