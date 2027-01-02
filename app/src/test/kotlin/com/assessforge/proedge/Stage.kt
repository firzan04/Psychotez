package com.assessforge.proedge

import android.Manifest
import android.app.Application
import androidx.lifecycle.LifecycleOwner
import androidx.test.core.app.ApplicationProvider
import com.assessforge.proedge.core.media.CameraPicture
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.CameraUse
import com.assessforge.proedge.core.media.CarefulEars
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.core.media.FileLook
import com.assessforge.proedge.core.media.LiveEars
import com.assessforge.proedge.core.media.Microphone
import com.assessforge.proedge.core.media.RecordEnd
import com.assessforge.proedge.core.media.Recorded
import com.assessforge.proedge.core.media.SpeechFinder
import com.assessforge.proedge.core.media.StandIns
import com.assessforge.proedge.core.media.StudioCamera
import com.assessforge.proedge.core.media.WavFile
import id.psychotez.content.model.Lang
import id.psychotez.interview.FaceBox
import id.psychotez.interview.WINDOW
import id.psychotez.interview.WINDOW_MS
import id.psychotez.interview.peakDb
import java.io.File
import kotlin.math.sin
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import org.junit.rules.ExternalResource
import org.robolectric.Shadows

/** Half a second of a tone for somebody who speaks, and next to nothing for silence. */
private fun window(loud: Float) = FloatArray(WINDOW) { loud * sin(it * 0.3f) }

/** A camera, a microphone and a recogniser that do what a test tells them. The recorded files hold real sound, two seconds of speech and two of silence by turns. */
class Stage(private val allowed: Boolean = true) : ExternalResource() {
    val camera = Camera()
    class Camera : StudioCamera {
        override val picture = MutableStateFlow(CameraPicture()); var opens = CameraState.READY; var silent = false; var fullAfter: Long? = null; private var stopped = false; var use: CameraUse? = null; var films = 0
        override suspend fun open(owner: LifecycleOwner, use: CameraUse, lessDetail: Boolean) {
            this.use = use; picture.value = CameraPicture(opens, reportsFaces = true, faces = listOf(FACE), middle = 130f, rest = 120f)
            try { awaitCancellation() } finally { picture.value = CameraPicture() }
        }
        override suspend fun record(file: File, longestMs: Long, onTime: (Long) -> Unit): Recorded {
            check(use == CameraUse.RECORD && picture.value.state == CameraState.READY) { "the camera is not open for a film" }
            stopped = false; films++; var ms = 0L; val end: RecordEnd
            while (true) { delay(100); ms += 100; onTime(ms); val full = fullAfter?.let { ms >= it } == true; if (stopped || full || ms >= longestMs) { end = if (full) RecordEnd.NO_SPACE else RecordEnd.DONE; break } }
            WavFile(file).use { w -> repeat((ms / WINDOW_MS).toInt()) { i -> w.write(window(if (i * WINDOW_MS / 2_000 % 2 == 0) 0.3f else 0f)) } }
            return Recorded(end, ms, silent)
        }
        override fun stop() { stopped = true }
        fun faces(vararg all: FaceBox) = picture.update { it.copy(faces = all.toList()) }
    }
    val ears = Recogniser()
    class Recogniser : Ears {
        /** Null: no speech pack is installed. */
        var pack: String? = "asr-careful-whisper-base"; var said = listOf("Um, I led the small team.", "We checked every pump twice, and I wrote the list.", "The the plant was back after two days."); private var next = 0; var pace: Int? = null
        override suspend fun finder() = object : SpeechFinder { override fun push(window: FloatArray) = if (peakDb(window) > -30f) 1f else 0f; override fun close() = Unit }
        override suspend fun carefulPack(lang: Lang) = pack
        override suspend fun careful(lang: Lang) = pack?.let { id -> object : CarefulEars { override val pack = id; override fun write(samples: FloatArray) = said[next++ % said.size]; override fun close() = Unit } }
        override suspend fun live(lang: Lang): LiveEars? = null
        override fun pace(pack: String) = pace
        override fun measured(pack: String, workMs: Long, speechMs: Long) { pace = 300 }
    }
    val microphone = Mike()
    class Mike : Microphone {
        @Volatile var talking = false; @Volatile var taken = false
        override fun listen(loudspeaker: Boolean): Flow<FloatArray> = flow { check(!taken) { "another app holds the microphone" }; while (true) { emit(window(if (talking) 0.3f else 0.0005f)); delay(1) } }
    }
    /** Files that the phone could not open again. */
    var broken = false
    /** Bytes that the phone can still give. */
    var free = 40_000_000_000

    override fun before() {
        val app = ApplicationProvider.getApplicationContext<Application>(); if (allowed) allow(app); StandIns.space = { free }
        StandIns.camera = camera; StandIns.ears = ears; StandIns.microphone = microphone; StandIns.track = { file, take -> WavFile.read(file, take) }
        StandIns.check = { file -> if (broken || !file.isFile) FileLook(picture = false, sound = false, durationMs = 0) else FileLook(picture = file.extension == "mp4", sound = true, durationMs = WavFile.lengthMs(file)) }
    }
    override fun after() = StandIns.clear()
    fun allow(app: Application = ApplicationProvider.getApplicationContext()) = Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

    companion object { val FACE = FaceBox(0.32f, 0.28f, 0.68f, 0.64f) }
}
