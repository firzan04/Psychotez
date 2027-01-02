package com.assessforge.proedge.feature.interview

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.media.CameraPicture
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.CameraUse
import com.assessforge.proedge.core.media.StudioCamera
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr

private fun Context.has(all: List<String>) = all.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

/** Shows [content] once the phone allows what it needs, and says before why it asks. @param other a way on without the camera */
@Composable
internal fun Allowed(camera: Boolean, microphone: Boolean, modifier: Modifier = Modifier, other: (Pair<CharSequence, () -> Unit>)? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current; val wanted = remember(camera, microphone) { listOfNotNull(Manifest.permission.CAMERA.takeIf { camera }, Manifest.permission.RECORD_AUDIO.takeIf { microphone }) }
    var allowed by remember { mutableStateOf(context.has(wanted)) }; var refused by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = context.has(wanted); refused = !allowed }
    LifecycleResumeEffect(wanted) { allowed = context.has(wanted); onPauseOrDispose {} } // the user may come back from the settings
    if (allowed) return content()
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Words(tr(if (camera && microphone) R.string.iv_allow_both else if (camera) R.string.iv_allow_camera else R.string.iv_allow_microphone), weight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium, align = TextAlign.Center)
        Words(tr(R.string.iv_allow_why), align = TextAlign.Center)
        MainButton(tr(R.string.iv_allow), Modifier.fillMaxWidth()) { ask.launch(wanted.toTypedArray()) }
        if (refused) { Muted(tr(R.string.iv_allow_refused)); SideButton(tr(R.string.iv_allow_settings), Modifier.fillMaxWidth()) { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        other?.let { (text, go) -> SideButton(text, Modifier.fillMaxWidth(), onClick = go) }
    }
}

/** Keeps the camera open as long as this is on the screen. */
@Composable
internal fun OpenCamera(camera: StudioCamera, use: CameraUse, lessDetail: Boolean = false) {
    val owner = LocalLifecycleOwner.current; LaunchedEffect(camera, owner, use, lessDetail) { camera.open(owner, use, lessDetail) }
}

/** The own picture, as in a mirror, with an oval as a guide. Without a picture it says why. */
@Composable
internal fun Mirror(camera: StudioCamera, modifier: Modifier = Modifier, guide: Boolean = true, good: Boolean = false, over: @Composable () -> Unit = {}) {
    val picture by camera.picture.collectAsStateWithLifecycle(); val name = tr(R.string.iv_mirror_name).toString()
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF101418)).semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        picture.surface?.let { CameraXViewfinder(it, Modifier.fillMaxSize()) }
        if (picture.state.failed) Trouble(picture) else if (!picture.ready) Words(tr(R.string.iv_camera_opening), Modifier.padding(20.dp), color = Color.White, align = TextAlign.Center) else if (guide) Guide(good)
        over()
    }
}

@Composable
private fun Trouble(p: CameraPicture) = Words(tr(when (p.state) {
    CameraState.NO_CAMERA -> R.string.iv_camera_none; CameraState.IN_USE -> R.string.iv_camera_in_use; CameraState.DISABLED -> R.string.iv_camera_disabled; else -> R.string.iv_camera_broken
}), Modifier.padding(20.dp), color = Color.White, align = TextAlign.Center)

@Composable
private fun Guide(good: Boolean) = Canvas(Modifier.fillMaxSize()) {
    val h = minOf(size.height * 0.62f, size.width * 0.62f * 1.35f); val w = h / 1.35f
    drawOval(if (good) Color(0xFF7BD88F) else Color.White.copy(alpha = 0.75f), Offset((size.width - w) / 2, size.height * 0.44f - h / 2), Size(w, h), style = Stroke(3.dp.toPx(), pathEffect = if (good) null else PathEffect.dashPathEffect(floatArrayOf(24f, 16f))))
}

/** The phone keeps the way it is held while the camera films, because turning it would end the recording. */
@Composable
internal fun HeldStill() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) { val before = activity.requestedOrientation; activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED; onDispose { activity.requestedOrientation = before } }
}
internal val CameraPicture.ready get() = state == CameraState.READY
