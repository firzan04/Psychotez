package com.assessforge.proedge.core.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.interview.Resampler
import id.psychotez.interview.SPEECH_RATE
import id.psychotez.interview.WINDOW
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/** The file holds no sound that this phone can read. */
class NoSoundException(message: String) : IOException(message)

/** Collects samples of any number and hands them on in windows of [WINDOW]. */
internal class Windows(private val take: (FloatArray) -> Unit) {
    private var open = FloatArray(WINDOW); private var filled = 0
    fun push(samples: FloatArray) { for (x in samples) { open[filled++] = x; if (filled == WINDOW) { take(open); open = FloatArray(WINDOW); filled = 0 } } }
    /** The last window is filled up with silence. */
    fun end() { if (filled > 0) take(open) }
}

/** Reads the sound of a video or a sound file as 16,000 samples a second, one channel, in windows of 512. */
fun interface SoundTrack {
    /** Blocks. @return length in milliseconds. @throws NoSoundException */
    fun read(file: File, take: (FloatArray) -> Unit): Long
}

internal object RealSoundTrack : SoundTrack {
    override fun read(file: File, take: (FloatArray) -> Unit): Long = if (file.extension == "wav") WavFile.read(file, take) else decode(file, take)

    private fun decode(file: File, take: (FloatArray) -> Unit): Long {
        val extractor = MediaExtractor(); var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: throw NoSoundException("no sound track")
            val format = extractor.getTrackFormat(track); extractor.selectTrack(track)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            decoder.configure(format, null, null, 0); decoder.start()
            val windows = Windows(take); var resampler: Resampler? = null; var rate = 0; var channels = 1; var float = false; var heard = 0L
            val info = MediaCodec.BufferInfo(); var fed = false
            while (true) {
                if (!fed) {
                    val slot = decoder.dequeueInputBuffer(WAIT_US)
                    if (slot >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(slot)!!, 0)
                        if (size < 0) { decoder.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                        else { decoder.queueInputBuffer(slot, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, WAIT_US)
                if (out < 0) continue
                if (info.size > 0) {
                    // Only the running decoder knows the true numbers. Some files announce others.
                    val now = decoder.getOutputFormat(out); val nowRate = now.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = now.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = now.containsKey(MediaFormat.KEY_PCM_ENCODING) && now.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    if (nowRate != rate) { resampler?.let { windows.push(it.end()) }; rate = nowRate; resampler = Resampler(rate) }
                    val buffer = decoder.getOutputBuffer(out)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder())
                    val mono = mono(buffer, channels, float); heard += mono.size * 1_000_000L / rate; windows.push(resampler!!.push(mono))
                }
                decoder.releaseOutputBuffer(out, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            resampler?.let { windows.push(it.end()) }; windows.end()
            if (heard == 0L) throw NoSoundException("the sound track is empty")
            return heard / 1000
        } catch (error: IllegalStateException) { // also MediaCodec.CodecException
            throw NoSoundException("cannot decode: ${error::class.simpleName}")
        } catch (error: IllegalArgumentException) {
            throw NoSoundException("cannot decode: ${error::class.simpleName}")
        } finally {
            codec?.release(); extractor.release()
        }
    }

    private fun mono(buffer: ByteBuffer, channels: Int, float: Boolean): FloatArray {
        if (float) { val b = buffer.asFloatBuffer(); return FloatArray(b.remaining() / channels) { i -> var s = 0f; for (c in 0 until channels) s += b.get(i * channels + c); s / channels } }
        val b: ShortBuffer = buffer.asShortBuffer(); return FloatArray(b.remaining() / channels) { i -> var s = 0f; for (c in 0 until channels) s += b.get(i * channels + c); s / channels / 32_768f }
    }
    private const val WAIT_US = 10_000L
}

/** Writes and reads the plain sound files of the voice interview: 16,000 samples a second, 16 bits, one channel. */
class WavFile(private val file: File) : AutoCloseable {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(HEADER)) }
    private var samples = 0L; private var closed = false
    val durationMs get() = samples * 1000 / SPEECH_RATE

    fun write(window: FloatArray) {
        val bytes = ByteBuffer.allocate(window.size * 2).order(ByteOrder.LITTLE_ENDIAN); for (x in window) bytes.putShort((x.coerceIn(-1f, 1f) * 32_767).toInt().toShort())
        out.write(bytes.array()); samples += window.size
    }
    /** The sizes stand at the front, so they are written last. A file that lost them is still read, by its length. */
    override fun close() {
        if (closed) return
        closed = true; val data = (samples * 2).toInt()
        out.seek(0); out.write(ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".encodeToByteArray()).putInt(data + HEADER - 8).put("WAVEfmt ".encodeToByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(SPEECH_RATE).putInt(SPEECH_RATE * 2).putShort(2).putShort(16).put("data".encodeToByteArray()).putInt(data).array())
        out.close()
    }

    companion object {
        const val HEADER = 44
        /** How long a file is that was never closed. */
        fun lengthMs(file: File) = (file.length() - HEADER).coerceAtLeast(0) * 1000 / (SPEECH_RATE * 2)
        fun read(file: File, take: (FloatArray) -> Unit): Long {
            if (file.length() <= HEADER) throw NoSoundException("the file is empty")
            var total = 0L; val windows = Windows(take)
            file.inputStream().buffered(1 shl 16).use { input ->
                input.skipNBytesSafe(HEADER); val part = ByteArray(8_192)
                while (true) {
                    val n = input.readNBytesSafe(part); if (n < 2) break
                    val shorts = ByteBuffer.wrap(part, 0, n and 1.inv()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); windows.push(FloatArray(shorts.remaining()) { shorts.get(it) / 32_768f }); total += n / 2
                }
            }
            windows.end(); return total * 1000 / SPEECH_RATE
        }
        private fun java.io.InputStream.skipNBytesSafe(n: Int) { var left = n.toLong(); while (left > 0) { val s = skip(left); if (s <= 0) return; left -= s } }
        private fun java.io.InputStream.readNBytesSafe(into: ByteArray): Int { var n = 0; while (n < into.size) { val r = read(into, n, into.size - n); if (r < 0) break; n += r }; return n }
    }
}

/** What the user says, in windows of 512 samples. Nothing is kept here. */
fun interface Microphone {
    /** @param loudspeaker the app speaks through the loudspeaker, so its own voice must be taken out of the sound. @throws IllegalStateException when another app holds the microphone */
    fun listen(loudspeaker: Boolean): Flow<FloatArray>
}

@Singleton
internal class RealMicrophone @Inject constructor(@param:ApplicationContext private val context: Context) : Microphone {
    @SuppressLint("MissingPermission") // the screen asks before the interview starts
    override fun listen(loudspeaker: Boolean): Flow<FloatArray> = callbackFlow {
        val least = AudioRecord.getMinBufferSize(SPEECH_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = AudioRecord.Builder().apply { if (Build.VERSION.SDK_INT >= 31) setContext(context) }
            .setAudioSource(if (loudspeaker) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SPEECH_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(least, SPEECH_RATE)).build() // half a second, so that a busy phone loses nothing
        val echo = if (loudspeaker && AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true } else null
        check(recorder.state == AudioRecord.STATE_INITIALIZED) { "the microphone does not open" }
        recorder.startRecording()
        check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "another app holds the microphone" }
        val worker = thread(name = "microphone") {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val part = ShortArray(WINDOW)
            while (true) {
                var n = 0
                while (n < WINDOW) { val r = recorder.read(part, n, WINDOW - n); if (r <= 0) { close(if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) IOException("microphone error $r") else null); return@thread }; n += r }
                if (trySend(FloatArray(WINDOW) { part[it] / 32_768f }).isClosed) return@thread
            }
        }
        awaitClose { recorder.stop(); worker.join(1_000); echo?.release(); recorder.release() }
    }.buffer(Channel.UNLIMITED)
}

