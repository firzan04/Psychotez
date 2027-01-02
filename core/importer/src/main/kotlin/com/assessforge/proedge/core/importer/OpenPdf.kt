package com.assessforge.proedge.core.importer

import com.assessforge.proedge.core.nativeai.PdfReader
import id.psychotez.content.imports.Area
import id.psychotez.content.imports.CutPicture
import id.psychotez.content.imports.Marks
import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.PdfPage
import id.psychotez.content.imports.Raster
import id.psychotez.content.imports.StoredFigure
import java.io.File
import java.io.RandomAccessFile
import java.util.TreeSet
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** PDFium keeps global state, so everything that touches it in this app runs here, one call after the other. */
object PdfThread {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "pdf").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()

    internal fun <T> submit(job: () -> T): Future<T> = executor.submit(Callable(job))
    suspend fun <T> run(job: () -> T): T = withContext(dispatcher) { job() }
}

/**
 * Remembers in a small file which page is being read. When a page brings the whole app down, the file still tells
 * which one it was. It has to survive the app, not a power cut, so nothing waits for the storage.
 */
internal class PageMarker(private val file: File) : AutoCloseable {
    private val access = RandomAccessFile(file, "rw")

    /** The page that the last run never finished, or 0. */
    fun unfinished(): Int = if (access.length() < 4) 0 else { access.seek(0); access.readInt() }
    fun set(page: Int) { access.seek(0); access.writeInt(page) }

    /** An import that ends in order leaves nothing behind. */
    override fun close() { access.close(); file.delete() }
}

/** Keeps a picture without loss and returns how many bytes it takes. */
fun interface PictureWriter { fun write(picture: Raster, file: File): Int }

/** Too many pages hang. Going on would only wait. */
internal class PagesHang : Exception()

/**
 * Hands the pages of a PDF to the parser and reads some ahead, so that two processor cores share the work.
 *
 * @param skipped pages that ended the app twice before
 * @param onPage called with every page that was handed out
 */
internal class OpenPdf(
    private val reader: PdfReader,
    private val marker: PageMarker,
    private val skipped: Set<Int>,
    private val pictures: File,
    private val writer: PictureWriter,
    private val alive: () -> Boolean,
    private val onPage: () -> Unit,
) : PageSource, AutoCloseable {
    override val pageCount: Int = reader.pageCount
    val failed = TreeSet(skipped)
    private val ahead = HashMap<Int, Future<PdfPage>>()
    private var last = 0
    private var hangs = 0

    override fun page(number: Int): PdfPage? {
        checkAlive()
        onPage()
        if (number in failed) return null
        val page = await(number)
        if (number == last + 1) for (n in number + 1..minOf(number + AHEAD, pageCount)) if (n !in failed) ahead.getOrPut(n) { read(n) }
        last = number
        return page
    }

    private fun checkAlive() { if (!alive()) throw CancellationException("the import was stopped") }

    private fun read(number: Int): Future<PdfPage> = PdfThread.submit { guarded(number) { reader.read(number - 1).unpack(number - 1) } }

    /** Runs on the PDF thread. */
    private fun <T> guarded(number: Int, job: () -> T): T {
        marker.set(number)
        return try { job() } finally { marker.set(0) }
    }

    /** A page may fail or take too long twice. Then the import goes on without it. */
    private fun await(number: Int): PdfPage? {
        repeat(ATTEMPTS) {
            val pending = ahead.remove(number) ?: read(number)
            try {
                return pending.get(PATIENCE_SECONDS, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                ahead[number] = pending // still at work: wait for the same one again
                if (++hangs >= MANY_HANGS) throw PagesHang()
                checkAlive()
            } catch (error: ExecutionException) {
                (error.cause as? Error)?.let { throw it }
            }
        }
        ahead.remove(number)?.cancel(false)
        failed += number
        return null
    }

    /** Pixels of a rectangle of the page, at [scale] pixels per point. */
    fun pixels(page: PdfPage, area: Area, scale: Float): Raster {
        checkAlive()
        val width = ((area.x1 - area.x0) * scale).toInt().coerceAtLeast(1); val height = ((area.y1 - area.y0) * scale).toInt().coerceAtLeast(1)
        val pixels = PdfThread.submit {
            guarded(page.number) { reader.render(page.number - 1, scale, (area.x0 * scale).toInt(), ((page.height - area.y1) * scale).toInt(), width, height) }
        }.get()
        return Raster(width, height, pixels)
    }

    override fun picture(page: PdfPage, area: Area): StoredFigure? {
        val scale = minOf(PICTURE_DPI / 72, WIDEST / (area.x1 - area.x0))
        val cut = Marks.clean(pixels(page, area, scale), page, area, scale).trimmed()
        val hash = cut.hash()
        val file = pictures.resolve("$hash.webp")
        if (!file.exists()) {
            pictures.mkdirs()
            val part = pictures.resolve("$hash.part")
            writer.write(cut, part)
            if (!part.renameTo(file)) return null
        }
        return CutPicture(hash, cut.width / scale, cut.height / scale, file.name, file.length().toInt(), showsKey = Marks.showsYellow(cut))
    }

    override fun close() {
        for (pending in ahead.values) pending.cancel(false)
        PdfThread.submit { reader.close(); marker.close() } // without waiting, because a page may hang
    }

    private companion object {
        const val AHEAD = 8
        const val ATTEMPTS = 2
        const val PATIENCE_SECONDS = 20L
        const val MANY_HANGS = 6
        const val PICTURE_DPI = 300f
        const val WIDEST = 1440f
    }
}
