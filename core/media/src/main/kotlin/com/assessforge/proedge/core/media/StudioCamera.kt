package com.assessforge.proedge.core.media

import androidx.camera.core.SurfaceRequest
import androidx.lifecycle.LifecycleOwner
import id.psychotez.interview.FaceBox
import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** MIRROR shows the picture, CHECK also measures the light, RECORD can film. */
enum class CameraUse { MIRROR, CHECK, RECORD }
enum class CameraState {
    CLOSED, OPENING, READY, NO_CAMERA, IN_USE, DISABLED, BROKEN;
    val failed get() = this >= NO_CAMERA
}

/**
 * @property faces null as long as the phone reports none at all, which is not the same as an empty picture
 * @property reportsFaces false when this phone cannot find faces by itself. Null until that is known
 */
data class CameraPicture(val state: CameraState = CameraState.CLOSED, val surface: SurfaceRequest? = null, val reportsFaces: Boolean? = null, val faces: List<FaceBox>? = null, val middle: Float? = null, val rest: Float? = null)

enum class RecordEnd { DONE, NO_SPACE, FAILED }
/** @property silent the phone gave the app no sound, for example because another app held the microphone */
data class Recorded(val end: RecordEnd, val durationMs: Long, val silent: Boolean, val detail: String? = null)

/** The front camera. Behind an interface, because a computer that runs the tests has none. */
interface StudioCamera {
    val picture: StateFlow<CameraPicture>
    /** Opens the camera and keeps it until the caller is cancelled. All models leave the memory first when it will film. */
    suspend fun open(owner: LifecycleOwner, use: CameraUse, lessDetail: Boolean = false)
    /** Films until [stop], or until [longestMs] have passed. Needs a camera that was opened for RECORD. @param onTime gets the recorded time */
    suspend fun record(file: File, longestMs: Long, onTime: (Long) -> Unit): Recorded
    fun stop()
}
