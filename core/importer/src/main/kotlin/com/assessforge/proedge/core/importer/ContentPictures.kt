package com.assessforge.proedge.core.importer

import android.graphics.Bitmap
import android.util.LruCache
import com.assessforge.proedge.core.nativeai.PdfOpenException
import com.assessforge.proedge.core.nativeai.PdfReader
import com.assessforge.proedge.ui.FigureSource
import com.assessforge.proedge.ui.LoadedFigure
import com.assessforge.proedge.ui.loadPicture
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.imports.buildLines
import id.psychotez.content.model.AssetKind
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.VectorFigure
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Drawings of questions from the database, pictures from the app's own folder, and whole pages from the kept PDF. */
@Singleton
class ContentPictures @Inject constructor(private val dao: LibraryDao, private val folders: ImportFolders) : FigureSource {
    private val recent = LruCache<String, LoadedFigure>(48)

    override suspend fun figure(sha256: String): LoadedFigure? = recent[sha256] ?: withContext(Dispatchers.Default) {
        val asset = dao.asset(sha256) ?: return@withContext null
        val figure = when (asset.kind) {
            AssetKind.VECTOR -> asset.vectorJson?.let { LoadedFigure.Vector(ContentJson.decodeFromString(VectorFigure.serializer(), it)) }
            AssetKind.RASTER -> asset.filePath?.let { loadPicture(folders.pictures.resolve(it), asset.widthPt, asset.heightPt) }
        }
        figure?.also { recent.put(sha256, it) }
    }

    /** @property focus how far down the searched words stand, from 0 at the top to 1 */
    class PageView(val image: Bitmap, val focus: Float?)

    /** Draws a page of the original file. Null when the file is gone or needs a password. */
    suspend fun page(sha256: String, page: Int, widthPixels: Int, words: String? = null): PageView? {
        val file = folders.source(sha256)
        if (!file.exists()) return null
        return PdfThread.run {
            try {
                PdfReader.open(file.path).use { reader ->
                    if (page !in 1..reader.pageCount) return@use null
                    val content = reader.read(page - 1).unpack(page - 1)
                    val scale = widthPixels / content.width; val height = (content.height * scale).toInt()
                    val pixels = reader.render(page - 1, scale, 0, 0, widthPixels, height)
                    val line = words?.let { w -> val start = w.filter { !it.isWhitespace() }.take(24); buildLines(content, 0f, content.height, 1).firstOrNull { l -> start.length >= 8 && start in l.text.filter { !it.isWhitespace() } } }
                    PageView(Bitmap.createBitmap(pixels, widthPixels, height, Bitmap.Config.ARGB_8888), line?.let { 1 - it.y / content.height })
                }
            } catch (_: PdfOpenException) {
                null
            }
        }
    }
}
