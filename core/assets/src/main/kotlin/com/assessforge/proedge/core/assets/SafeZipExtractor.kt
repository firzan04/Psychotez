package com.assessforge.proedge.core.assets

import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** The archive is damaged, or it contains something that an honest pack never has. */
class CorruptArchiveException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Unpacks .zip and .tar.bz2 packs. Despite the matching hash it trusts nothing inside: no entry can leave the
 * target folder ("Zip Slip"), links are refused, and the size and number of files are limited.
 */
class SafeZipExtractor(private val maxEntries: Int = 20_000) {
    /**
     * @param maxBytes unpacked size at which the archive counts as a trap
     * @param onProgress gets the finished part (0 to 1) after every 64 KB. It may throw to stop the job.
     */
    fun extract(archive: File, format: PackFormat, target: File, maxBytes: Long, skip: List<String> = emptyList(), onProgress: (Double) -> Unit = {}): List<InstalledFile> {
        val job = Job(target, maxBytes, skip.map(::PathPattern))
        when (format) {
            PackFormat.ZIP -> job.unzip(archive, onProgress)
            PackFormat.TAR_BZ2 -> job.untar(archive, onProgress)
            PackFormat.SINGLE_FILE -> throw IllegalArgumentException("not an archive")
        }
        if (job.files.isEmpty()) throw CorruptArchiveException("the archive is empty")
        onProgress(1.0)
        return job.files
    }

    private inner class Job(target: File, private val maxBytes: Long, private val skip: List<PathPattern>) {
        val files = mutableListOf<InstalledFile>()
        private val root = target.apply { mkdirs() }.canonicalFile
        private val buffer = ByteArray(BUFFER_BYTES)
        private var entries = 0
        private var bytes = 0L

        fun unzip(archive: File, onProgress: (Double) -> Unit) = ZipFile(archive).use { zip ->
            val all = zip.entries().toList()
            // Sizes may be missing (-1), so each entry also counts for one.
            val totalWork = all.sumOf { maxOf(0, it.size) + 1 }.coerceAtLeast(1)
            var done = 0L
            for (entry in all) {
                val before = bytes
                if (entry.isDirectory) folder(entry.name)
                else zip.getInputStream(entry).use { file(entry.name, it) { onProgress((done + bytes - before).toDouble() / totalWork) } }
                done += maxOf(0, entry.size) + 1
                onProgress(done.toDouble() / totalWork)
            }
        }

        fun untar(archive: File, onProgress: (Double) -> Unit) {
            // A tar file has no table of contents. The share of compressed bytes read so far moves just as smoothly.
            val size = archive.length().coerceAtLeast(1)
            val counter = CountingStream(archive.inputStream().buffered(BUFFER_BYTES))
            TarArchiveInputStream(BZip2CompressorInputStream(counter, true)).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val progress = { onProgress(counter.count.toDouble() / size) }
                    when {
                        entry.isDirectory -> folder(entry.name)
                        entry.isSymbolicLink || entry.isLink || !entry.isFile -> throw CorruptArchiveException("link or device in the archive: ${entry.name}")
                        else -> file(entry.name, tar, progress)
                    }
                    progress()
                }
            }
        }

        private fun folder(name: String) {
            count()
            if (name.trim('/', '.').isEmpty()) return // "./" is the target folder itself
            val dir = resolve(name)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create folder $name")
        }

        private fun file(name: String, input: InputStream, onChunk: () -> Unit) {
            count()
            val out = resolve(name)
            val path = out.relativeTo(root).invariantSeparatorsPath
            if (path == InstalledPack.FILE_NAME) throw CorruptArchiveException("reserved file name: $path")
            if (skip.any { it.matches(path) }) return
            if (out.exists()) throw CorruptArchiveException("the archive has two files called $path")
            out.parentFile?.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            val start = bytes
            FileOutputStream(out).use { output ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    bytes += count
                    if (bytes > maxBytes) throw CorruptArchiveException("the archive unpacks to more than $maxBytes bytes")
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    onChunk()
                }
                // Models are big enough to be lost in a power cut. For hundreds of tiny files this would be slow.
                if (bytes - start > 1_000_000) output.fd.sync()
            }
            files += InstalledFile(path, bytes - start, digest.hex())
        }

        private fun count() {
            if (++entries > maxEntries) throw CorruptArchiveException("the archive has more than $maxEntries entries")
        }

        private fun resolve(name: String): File {
            val clean = name.replace('\\', '/')
            if (clean.isEmpty() || clean.startsWith("/") || clean.any { it.code < 32 } || clean.split('/').any { it == ".." }) {
                throw CorruptArchiveException("unsafe path in the archive: $name")
            }
            val file = File(root, clean).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) throw CorruptArchiveException("unsafe path in the archive: $name")
            return file
        }
    }

    private class CountingStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it >= 0) count++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count += it }
    }
}
