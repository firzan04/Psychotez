package com.assessforge.proedge.core.media

import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What is really inside a recorded file, whatever the recorder said about it. */
data class FileLook(val picture: Boolean, val sound: Boolean, val durationMs: Long)

/** Opens a finished recording before anybody sees it, so that no player ever stays black without a reason. */
fun interface TakeCheck { suspend fun look(file: File): FileLook }

internal object RealTakeCheck : TakeCheck {
    override suspend fun look(file: File): FileLook = withContext(Dispatchers.IO) {
        val nothing = FileLook(picture = false, sound = false, durationMs = 0)
        if (file.length() == 0L) return@withContext nothing
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            var picture = false; var sound = false; var length = 0L
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i); val kind = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!kind.startsWith("video/") && !kind.startsWith("audio/")) continue
                // A track that is announced and holds nothing does not count.
                extractor.selectTrack(i); val filled = extractor.sampleSize > 0; extractor.unselectTrack(i); extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                if (!filled) continue
                if (kind.startsWith("video/")) picture = true else sound = true
                if (format.containsKey(MediaFormat.KEY_DURATION)) length = maxOf(length, format.getLong(MediaFormat.KEY_DURATION) / 1000)
            }
            FileLook(picture, sound, length)
        } catch (error: IOException) {
            Log.w("TakeCheck", "cannot be opened: ${error::class.simpleName}"); nothing
        } catch (error: IllegalArgumentException) {
            Log.w("TakeCheck", "cannot be read: ${error::class.simpleName}"); nothing
        } finally {
            extractor.release()
        }
    }
}
