package com.assessforge.proedge.core.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import com.assessforge.proedge.core.database.MediaFileDao
import com.assessforge.proedge.core.database.MediaFileRow
import com.assessforge.proedge.core.database.MediaKind
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** How many bytes the phone can give for files in a folder. */
fun interface FreeSpace { fun at(folder: File): Long }

internal class RealFreeSpace(private val context: Context) : FreeSpace {
    override fun at(folder: File): Long = try {
        val storage = context.getSystemService(StorageManager::class.java)
        storage.getAllocatableBytes(storage.getUuidForPath(folder))
    } catch (_: IOException) {
        folder.usableSpace
    }
}

/** Keeps the recordings. They lie in the app's own folder, no backup holds them, and only the user deletes them. */
@Singleton
class MediaFiles @Inject constructor(@param:ApplicationContext private val context: Context, private val dao: MediaFileDao, private val space: FreeSpace) {
    /** The app's folder on the shared storage, where the system settings count it as data of this app. */
    val folder: File get() = (context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir.resolve("movies")).resolve("interviews").apply { mkdirs() }
    val all: Flow<List<MediaFileRow>> = dao.observeAll()

    fun file(id: String, kind: MediaKind): File = folder.resolve("$id.${if (kind == MediaKind.INTERVIEW_VIDEO) "mp4" else "wav"}")
    suspend fun keep(id: String, kind: MediaKind, file: File, durationMs: Long, at: Long) = dao.save(MediaFileRow(id, file.path, kind, durationMs, file.length(), at))

    /** Null when the recording is not on this phone, for example after results came from another one. */
    suspend fun find(id: String): MediaFileRow? = withContext(Dispatchers.IO) { dao.find(id)?.takeIf { File(it.path).isFile } }
    suspend fun delete(id: String) = withContext(Dispatchers.IO) { dao.find(id)?.let { File(it.path).delete() }; dao.delete(id) }

    /** Bytes the phone can give, including what it would clear for the app. */
    fun free(): Long = space.at(folder)

    /** Copies a recording to where the gallery or the music app finds it. */
    suspend fun toGallery(row: MediaFileRow, name: String) = withContext(Dispatchers.IO) {
        val video = row.kind == MediaKind.INTERVIEW_VIDEO; val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name + if (video) ".mp4" else ".wav")
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "audio/x-wav")
            put(MediaStore.MediaColumns.RELATIVE_PATH, (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC) + "/AssessForge")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val place = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(place, values) ?: throw IOException("the gallery takes no file")
        try {
            File(row.path).inputStream().use { from -> (resolver.openOutputStream(uri) ?: throw IOException("the gallery takes no file")).use { from.copyTo(it) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (error: IOException) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    fun uri(row: MediaFileRow): Uri = Uri.fromFile(File(row.path))
}
