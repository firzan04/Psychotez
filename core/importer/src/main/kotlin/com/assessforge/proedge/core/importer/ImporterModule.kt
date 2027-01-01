package com.assessforge.proedge.core.importer

import android.content.Context
import android.graphics.Bitmap
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.Raster
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.CorrectionPack
import id.psychotez.progress.DecisionDao
import id.psychotez.progress.ProgressDao
import java.io.File
import java.io.IOException
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object ImporterModule {
    @Provides
    @Singleton
    fun folders(@ApplicationContext context: Context) = ImportFolders(context.noBackupFilesDir)

    @Provides
    @Singleton
    fun catalogue(@ApplicationContext context: Context): Catalogue = ContentJson.decodeFromString(Catalogue.serializer(), context.text("catalogue.json"))

    @Provides
    @Singleton
    fun otherLanguage(database: ContentDatabase, folders: ImportFolders) = OtherLanguage(database, folders.texts)

    @Provides
    @Singleton
    fun runner(@ApplicationContext context: Context, database: ContentDatabase, folders: ImportFolders, catalogue: Catalogue, review: ReviewStore, other: OtherLanguage): ImportRunner = ImportRunner(
        database, folders, catalogue, ContentJson.decodeFromString(CorrectionPack.serializer(), context.text("corrections.json")), ::writeWebp, openOcr = { TesseractOcr.open(context) }, decided = { review.applyDecisions() }, translate = { other.apply(it) },
    )

    @Provides
    @Singleton
    fun sheets(database: ContentDatabase, catalogue: Catalogue, decisions: DecisionDao) = SheetImporter(database, catalogue, decisions)

    @Provides
    @Singleton
    fun questionFiles(database: ContentDatabase, catalogue: Catalogue, folders: ImportFolders, packs: ProgressDao, review: ReviewStore, other: OtherLanguage) = QuestionFiles(database, catalogue, folders, packs, decided = { review.applyDecisions() }, translate = { other.apply(it) })

    @Provides
    @Singleton
    fun demo(@ApplicationContext context: Context, database: ContentDatabase, catalogue: Catalogue) = DemoSet(database, catalogue, { context.text("demo.json") })

    private fun Context.text(asset: String) = assets.open(asset).use { it.readBytes().decodeToString() }

    private fun writeWebp(picture: Raster, file: File): Int {
        val pixels = IntArray(picture.pixels.size) { picture.pixels[it] or (0xFF shl 24) }
        val bitmap = Bitmap.createBitmap(pixels, picture.width, picture.height, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it)) throw IOException("cannot keep a picture") }
        } finally {
            bitmap.recycle()
        }
        return file.length().toInt()
    }
}
