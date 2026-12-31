package com.assessforge.proedge.core.importer

import android.content.Context
import com.googlecode.tesseract.android.TessBaseAPI
import id.psychotez.content.imports.Raster
import java.io.File
import java.io.IOException

/** Tesseract runs on the phone, offline, and sends nothing anywhere. */
internal class TesseractOcr private constructor(private val api: TessBaseAPI) : PageOcr {
    override fun read(picture: Raster, dpi: Int): ReadText {
        val grey = ByteArray(picture.pixels.size) { i ->
            val p = picture.pixels[i]
            (((p shr 16 and 255) * 77 + (p shr 8 and 255) * 151 + (p and 255) * 28) shr 8).toByte()
        }
        api.setImage(grey, picture.width, picture.height, 1, picture.width)
        api.setVariable("user_defined_dpi", dpi.toString())
        val text = api.utF8Text.orEmpty()
        val confidence = api.meanConfidence().coerceIn(0, 100) / 100f
        api.clear()
        return ReadText(text, confidence)
    }

    override fun close() = api.recycle()

    companion object {
        private val LANGUAGES = listOf("eng", "ind")

        fun open(context: Context): TesseractOcr {
            val root = File(context.noBackupFilesDir, "ocr")
            val models = File(root, "tessdata").apply { mkdirs() }
            for (language in LANGUAGES) copyModel(context, "$language.traineddata", models)
            val api = TessBaseAPI()
            if (!api.init(root.path, LANGUAGES.joinToString("+"), TessBaseAPI.OEM_LSTM_ONLY)) { api.recycle(); throw IOException("Tesseract does not start") }
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            return TesseractOcr(api)
        }

        /** Tesseract reads its letters from a real file. A changed size means that a new app brought new ones. */
        private fun copyModel(context: Context, name: String, folder: File) {
            val target = File(folder, name)
            val bytes = context.assets.open("tessdata/$name").use { it.readBytes() }
            if (target.length() == bytes.size.toLong()) return
            val part = File(folder, "$name.part")
            part.writeBytes(bytes)
            if (!part.renameTo(target)) throw IOException("cannot keep $name")
        }
    }
}
