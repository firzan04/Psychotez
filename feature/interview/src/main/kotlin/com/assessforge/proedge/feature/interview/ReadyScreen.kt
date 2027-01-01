package com.assessforge.proedge.feature.interview

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.media.CameraPicture
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.CameraUse
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.core.media.MediaFiles
import com.assessforge.proedge.core.media.Microphone
import com.assessforge.proedge.core.media.StudioCamera
import com.assessforge.proedge.core.media.VoiceLevel
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.KeepAwake
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.interview.FaceHint
import id.psychotez.interview.LightHint
import id.psychotez.interview.Volume
import id.psychotez.interview.WINDOW_MS
import id.psychotez.interview.batteryEnough
import id.psychotez.interview.faceHint
import id.psychotez.interview.lightHint
import id.psychotez.interview.meanDb
import id.psychotez.interview.peakDb
import id.psychotez.interview.quietEnough
import id.psychotez.interview.spaceFor
import id.psychotez.interview.volume
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Listening { VOICE, NOISE }
/** @property voice how loud the person spoke, null before the test. @property noise how loud the room is when nobody speaks */
data class ReadyState(val now: Listening? = null, val leftMs: Long = 0, val level: VoiceLevel = VoiceLevel(), val voice: Volume? = null, val noise: Float? = null, val lost: Boolean = false, val battery: Int = 100, val charging: Boolean = false, val missing: Long = 0)

@HiltViewModel
class ReadyModel @Inject constructor(@param:ApplicationContext private val context: Context, val camera: StudioCamera, private val microphone: Microphone, private val ears: Ears, private val media: MediaFiles) : ViewModel() {
    val state = MutableStateFlow(ReadyState()); private var job: Job? = null
    init { look() }
    fun look() {
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); val percent = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 100
        state.update { it.copy(battery = percent, charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0, missing = (spaceFor(180) - media.free()).coerceAtLeast(0)) }
    }
    /** Listens for five seconds. Nothing is kept. */
    fun listen(what: Listening) {
        job?.cancel(); job = viewModelScope.launch {
            state.update { it.copy(now = what, leftMs = TEST_MS, lost = false, voice = if (what == Listening.VOICE) null else it.voice, noise = if (what == Listening.NOISE) null else it.noise) }
            val peaks = ArrayList<Float>(); var energy = 0.0; var n = 0
            try {
                ears.finder().use { finder -> microphone.listen(loudspeaker = false).takeWhile { n * WINDOW_MS < TEST_MS + WARM_UP_MS }.collect { w ->
                    n++; if (n * WINDOW_MS <= WARM_UP_MS) return@collect // the first moments of a microphone are not true
                    val peak = peakDb(w); val speaks = finder.push(w) >= 0.5f; if (speaks) peaks += peak; energy += Math.pow(10.0, meanDb(w) / 10.0)
                    state.update { it.copy(level = VoiceLevel(peak, speaks), leftMs = (TEST_MS + WARM_UP_MS - n * WINDOW_MS).coerceAtLeast(0)) }
                } }
                // One loud syllable says little, so the voice is judged by what nine of ten moments stay below.
                if (what == Listening.VOICE) state.update { it.copy(voice = if (peaks.size < 15) Volume.QUIET else volume(peaks.sorted()[peaks.size * 9 / 10])) }
                else state.update { it.copy(noise = (10 * Math.log10(energy / (n - WARM_UP_MS / WINDOW_MS).coerceAtLeast(1))).toFloat()) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Ready", "no microphone", e); state.update { it.copy(lost = true) } } finally { state.update { it.copy(now = null) } }
        }
    }
    fun stop() { job?.cancel() }
    private companion object { const val TEST_MS = 5_000L; const val WARM_UP_MS = 320 }
}

/** Camera, light, voice, noise, battery and space, and a list for what the app cannot see. */
@Composable
fun ReadyScreen(go: InterviewNavigation, model: ReadyModel = hiltViewModel()) = ScreenFrame(tr(R.string.iv_ready_title), go::back) { modifier ->
    Allowed(camera = true, microphone = true, modifier.fillMaxSize()) { KeepAwake(); HeldStill(); OpenCamera(model.camera, CameraUse.CHECK); Ready(modifier, model) }
}

@Composable
private fun Ready(modifier: Modifier, model: ReadyModel) {
    val s by model.state.collectAsStateWithLifecycle(); val p by model.camera.picture.collectAsStateWithLifecycle(); val face = p.faces?.let(::faceHint)
    // Three seconds in a row, so that somebody who walks past does not count.
    var steady by remember { mutableStateOf(false) }; LaunchedEffect(face) { steady = false; if (face == FaceHint.GOOD) { delay(3_000); steady = true } }
    var late by remember { mutableStateOf(false) }; LaunchedEffect(p.ready) { late = false; if (!p.ready) { delay(3_000); late = true } }
    LaunchedEffect(Unit) { while (true) { delay(10_000); model.look() } }
    CardList(modifier) {
        item(key = "mirror") { Mirror(model.camera, Modifier.fillMaxWidth().height(340.dp), good = steady) }
        item(key = "camera") { InfoCard { CardTitle(tr(R.string.iv_ready_picture)); CameraLines(p, late, face, steady) } }
        item(key = "sound") { InfoCard {
            CardTitle(tr(R.string.iv_ready_sound)); if (s.lost) StatusLine(UiR.drawable.ic_warning, tr(R.string.iv_microphone_lost), App.colors.warn)
            if (s.now != null) { Words(tr(if (s.now == Listening.VOICE) R.string.iv_ready_read else R.string.iv_ready_hush), weight = FontWeight.SemiBold); LevelBar(s.level); Muted(tr(R.string.iv_seconds_left, (s.leftMs + 999) / 1000)); SideButton(tr(UiR.string.cancel), onClick = model::stop) } else {
                s.voice?.let { v -> Line(v == Volume.GOOD, tr(when (v) { Volume.GOOD -> R.string.iv_voice_good; Volume.QUIET -> R.string.iv_voice_quiet; Volume.LOUD -> R.string.iv_voice_loud })) }
                s.noise?.let { n -> Line(quietEnough(n), tr(if (quietEnough(n)) R.string.iv_noise_good else R.string.iv_noise_loud)) }
                MainButton(tr(if (s.voice == null) R.string.iv_test_voice else R.string.iv_test_voice_again), Modifier.fillMaxWidth()) { model.listen(Listening.VOICE) }; SideButton(tr(if (s.noise == null) R.string.iv_test_noise else R.string.iv_test_noise_again), Modifier.fillMaxWidth()) { model.listen(Listening.NOISE) }
            }
        } }
        item(key = "phone") { InfoCard {
            CardTitle(tr(R.string.iv_ready_phone)); val full = batteryEnough(s.battery, s.charging); Line(full, tr(if (s.charging) R.string.iv_battery_charging else if (full) R.string.iv_battery_good else R.string.iv_battery_low, s.battery))
            Line(s.missing == 0L, if (s.missing == 0L) tr(R.string.iv_space_good) else tr(R.string.iv_space_missing, fileSize(s.missing)))
        } }
        item(key = "hand") { InfoCard { CardTitle(tr(R.string.iv_hand_title)); Muted(tr(R.string.iv_hand_text)); var done by rememberSaveable { mutableLongStateOf(0) }
            HAND.forEachIndexed { i, t -> val on = done and (1L shl i) != 0L; Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).toggleable(on, role = Role.Checkbox) { done = done xor (1L shl i) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Checkbox(on, null); Words(tr(t), Modifier.weight(1f)) } }
        } }
        item(key = "note") { Muted(tr(R.string.iv_ready_note)) }
    }
}
private val HAND = listOf(R.string.iv_hand_laptop, R.string.iv_hand_browser, R.string.iv_hand_network, R.string.iv_hand_room, R.string.iv_hand_card, R.string.iv_hand_water)

@Composable
private fun CameraLines(p: CameraPicture, late: Boolean, face: FaceHint?, steady: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (p.ready) Line(true, tr(R.string.iv_camera_good)) else if (late || p.state.failed) Line(false, tr(if (p.state == CameraState.IN_USE) R.string.iv_camera_in_use else R.string.iv_camera_late)) else Muted(tr(R.string.iv_camera_opening))
    if (!p.ready) return@Column
    if (p.reportsFaces == false) Muted(tr(R.string.iv_face_unknown)) else if (face == null) Muted(tr(R.string.iv_face_looking)) else Line(if (face == FaceHint.GOOD) true.takeIf { steady } else false, tr(when (face) {
        FaceHint.GOOD -> if (steady) R.string.iv_face_good else R.string.iv_face_hold; FaceHint.NOBODY -> R.string.iv_face_nobody; FaceHint.TOO_MANY -> R.string.iv_face_many; FaceHint.CLOSER -> R.string.iv_face_closer; FaceHint.FURTHER -> R.string.iv_face_further
        FaceHint.LEFT -> R.string.iv_face_left; FaceHint.RIGHT -> R.string.iv_face_right; FaceHint.UP -> R.string.iv_face_up; FaceHint.DOWN -> R.string.iv_face_down
    }))
    val middle = p.middle; val rest = p.rest; if (middle != null && rest != null) { val l = lightHint(middle, rest); Line(l == LightHint.GOOD, tr(when (l) { LightHint.GOOD -> R.string.iv_light_good; LightHint.DARK -> R.string.iv_light_dark; LightHint.BRIGHT -> R.string.iv_light_bright; LightHint.BEHIND -> R.string.iv_light_behind })) }
}
/** Null is neither yes nor no yet. */
@Composable
private fun Line(good: Boolean?, text: CharSequence) = StatusLine(when (good) { true -> UiR.drawable.ic_check; false -> UiR.drawable.ic_warning; null -> UiR.drawable.ic_clock }, text, when (good) { true -> App.colors.good; false -> App.colors.warn; null -> App.colors.inkSoft })

@HiltViewModel
class MirrorModel @Inject constructor(val camera: StudioCamera) : ViewModel()

/** Only the picture, for looking into the camera while reading or thinking aloud. Nothing is recorded. */
@Composable
fun MirrorScreen(go: InterviewNavigation, model: MirrorModel = hiltViewModel()) = ScreenFrame(tr(R.string.iv_mirror_title), go::back) { modifier ->
    Allowed(camera = true, microphone = false, modifier.fillMaxSize()) { KeepAwake(); OpenCamera(model.camera, CameraUse.MIRROR)
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Muted(tr(R.string.iv_mirror_hint)); Box(Modifier.weight(1f).fillMaxWidth()) { Mirror(model.camera, Modifier.fillMaxSize(), guide = false) } }
    }
}
