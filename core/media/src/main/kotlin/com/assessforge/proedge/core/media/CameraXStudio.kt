package com.assessforge.proedge.core.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.MediaFormat
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.annotation.RequiresPermission
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState as XState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.AudioStats
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.assessforge.proedge.core.assets.HeavyWork
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.interview.brightness
import id.psychotez.interview.faceInPicture
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Only Preview and VideoCapture are bound while filming, the pair that every phone supports. CameraX is then the one owner of the microphone. */
@OptIn(ExperimentalCamera2Interop::class)
@Singleton
internal class CameraXStudio @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val heavy: HeavyWork,
    private val audio: UnifiedAudioEngine,
) : StudioCamera {
    private val mutablePicture = MutableStateFlow(CameraPicture())
    override val picture: StateFlow<CameraPicture> = mutablePicture.asStateFlow()
    private var recorder: Recorder? = null
    @Volatile private var recording: Recording? = null

    override suspend fun open(owner: LifecycleOwner, use: CameraUse, lessDetail: Boolean) {
        heavy.cameraOpens()
        if (use != CameraUse.RECORD) return show(owner, use, lessDetail)
        heavy.run(HeavyWork.Job.CAMERA) { audio.releaseIdle(); show(owner, use, lessDetail) }
    }

    private suspend fun show(owner: LifecycleOwner, use: CameraUse, lessDetail: Boolean): Nothing = withContext(Dispatchers.Main) {
        mutablePicture.value = CameraPicture(CameraState.OPENING)
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (error: IllegalStateException) { // CameraX wraps every reason why it cannot start in this one
            Log.w(TAG, "no camera", error); mutablePicture.value = CameraPicture(CameraState.BROKEN); awaitCancellation()
        }
        val front = CameraSelector.DEFAULT_FRONT_CAMERA
        if (!provider.hasCamera(front)) { mutablePicture.value = CameraPicture(CameraState.NO_CAMERA); awaitCancellation() }
        val info = provider.getCameraInfo(front); val faceMode = faceMode(info)
        val preview = preview(info, faceMode); val worker = Executors.newSingleThreadExecutor()
        val watcher = Observer<XState> { state -> mutablePicture.update { it.copy(state = state.ours(it.state)) } }
        try {
            mutablePicture.update { it.copy(reportsFaces = faceMode != null) }
            val cases = when (use) {
                CameraUse.MIRROR -> arrayOf(preview)
                CameraUse.CHECK -> arrayOf(preview, light(worker))
                CameraUse.RECORD -> arrayOf(preview, film(lessDetail))
            }
            provider.unbindAll()
            val camera = provider.bindToLifecycle(owner, front, *cases)
            preview.setSurfaceProvider { request -> mutablePicture.update { it.copy(surface = request) } }
            camera.cameraInfo.cameraState.observe(owner, watcher)
            awaitCancellation()
        } catch (error: IllegalArgumentException) { // this phone cannot do the combination
            Log.w(TAG, "cannot open the camera", error); mutablePicture.value = CameraPicture(CameraState.BROKEN); awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                stop(); recorder = null
                info.cameraState.removeObserver(watcher); provider.unbindAll(); worker.shutdown()
                mutablePicture.value = CameraPicture()
            }
        }
    }

    private fun XState.ours(before: CameraState): CameraState = when (error?.code) {
        null -> if (type == XState.Type.OPEN) CameraState.READY else if (before == CameraState.READY && type == XState.Type.CLOSED) CameraState.CLOSED else before
        XState.ERROR_CAMERA_IN_USE, XState.ERROR_MAX_CAMERAS_IN_USE -> CameraState.IN_USE
        XState.ERROR_CAMERA_DISABLED, XState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> CameraState.DISABLED
        else -> CameraState.BROKEN
    }

    private fun preview(info: CameraInfo, faceMode: Int?): Preview {
        val builder = Preview.Builder(); val extender = Camera2Interop.Extender(builder)
        if (faceMode != null) {
            val camera = Camera2CameraInfo.from(info); val sensor = camera.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 1, 1)
            extender.setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, faceMode)
            extender.setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val found = result.get(CaptureResult.STATISTICS_FACES) ?: return
                    val turned = info.getSensorRotationDegrees(builder.useCaseConfigRotation())
                    val faces = found.filter { it.score >= LEAST_SURE }.map { face ->
                        val b = face.bounds; faceInPicture((b.left - sensor.left).toFloat() / sensor.width(), (b.top - sensor.top).toFloat() / sensor.height(), (b.right - sensor.left).toFloat() / sensor.width(), (b.bottom - sensor.top).toFloat() / sensor.height(), turned, sensor.width().toFloat() / sensor.height(), PICTURE_RATIO)
                    }
                    mutablePicture.update { it.copy(faces = faces) }
                }
            })
        }
        return builder.build()
    }
    /** The phone is held still while it films, so the rotation at the start is the right one. */
    private fun Preview.Builder.useCaseConfigRotation(): Int = ContextCompat.getDisplayOrDefault(context).rotation

    /** What this camera can report about faces. Null when it reports none. */
    private fun faceMode(info: CameraInfo): Int? = Camera2CameraInfo.from(info).getCameraCharacteristic(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
        ?.filter { it != CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF }?.minOrNull()

    private fun light(worker: java.util.concurrent.Executor) = ImageAnalysis.Builder()
        .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build().apply {
            setAnalyzer(worker) { image ->
                image.use { val grey = it.planes[0]; val buffer = grey.buffer; val (middle, rest) = brightness({ i -> buffer.get(i).toInt() and 0xFF }, it.width, it.height, grey.rowStride); mutablePicture.update { old -> old.copy(middle = middle, rest = rest) } }
            }
        }

    private fun film(lessDetail: Boolean): VideoCapture<Recorder> {
        val sizes = if (lessDetail) listOf(Quality.HD, Quality.SD) else listOf(Quality.FHD, Quality.HD, Quality.SD)
        val made = Recorder.Builder()
            .setQualitySelector(QualitySelector.fromOrderedList(sizes, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
            .setVideoMimeType(MediaFormat.MIMETYPE_VIDEO_AVC)
            .setTargetVideoEncodingBitRate(6_000_000)
            .setTargetAudioChannelCount(1)
            .build().also { recorder = it }
        // The file is not mirrored: an interviewer sees the person as they are.
        return VideoCapture.Builder(made).setTargetFrameRate(Range(30, 30)).setMirrorMode(MirrorMode.MIRROR_MODE_OFF).build()
    }

    @SuppressLint("MissingPermission") // the screen asks before it shows the button
    override suspend fun record(file: File, longestMs: Long, onTime: (Long) -> Unit): Recorded = withContext(Dispatchers.Main) {
        val end = CompletableDeferred<Recorded>(); var heard = false
        val target = FileOutputOptions.Builder(file).setDurationLimitMillis(longestMs).build()
        val job = checkNotNull(recorder) { "the camera is closed" }.prepareRecording(context, target).soundOn().start(ContextCompat.getMainExecutor(context)) { event ->
            val stats = event.recordingStats; val ms = stats.recordedDurationNanos / 1_000_000
            if (stats.audioStats.audioState == AudioStats.AUDIO_STATE_ACTIVE) heard = true
            when (event) {
                is VideoRecordEvent.Status -> onTime(ms)
                is VideoRecordEvent.Finalize -> end.complete(Recorded(
                    when (event.error) {
                        VideoRecordEvent.Finalize.ERROR_NONE, VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED, VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> RecordEnd.DONE
                        VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE, VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED -> RecordEnd.NO_SPACE
                        else -> RecordEnd.FAILED
                    },
                    ms, silent = !heard, detail = if (event.hasError()) "${event.error} ${event.cause?.let { it::class.simpleName }.orEmpty()}".trim() else null,
                ))
            }
        }
        recording = job
        try {
            end.await()
        } finally {
            job.close(); recording = null // closing also ends a recording that still runs, and the file stays whole
        }
    }
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun androidx.camera.video.PendingRecording.soundOn() = withAudioEnabled()

    override fun stop() { recording?.stop() }

    private companion object {
        const val TAG = "Studio"
        /** Android's own manual says to leave out faces that are less sure than this, of 100. */
        const val LEAST_SURE = 50
        /** Width to height of the picture on the sensor. */
        const val PICTURE_RATIO = 16f / 9
    }
}
