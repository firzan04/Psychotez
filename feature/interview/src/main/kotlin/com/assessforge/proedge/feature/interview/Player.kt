package com.assessforge.proedge.feature.interview

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import id.psychotez.interview.MarkKind
import id.psychotez.interview.TimeMark
import kotlinx.coroutines.delay

/** Why a file does not play. [codec] is null when the phone could not even open it. */
class Unplayable(val codec: String?, val gone: Boolean = false)

/** One file in the player. Media3 keeps the pitch at every speed. */
@Stable
@OptIn(UnstableApi::class) // choosing the decoders is not yet a stable part of Media3
class Clip(context: Context, val uri: Uri) {
    val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true).setHandleAudioBecomingNoisy(true).build()
    var at by mutableLongStateOf(0); private set
    var length by mutableLongStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var speed by mutableFloatStateOf(1f); private set
    var hasPicture by mutableStateOf<Boolean?>(null); private set
    var problem by mutableStateOf<Unplayable?>(null); private set
    /** Start and end of the part that repeats. */
    var from by mutableStateOf<Long?>(null); private set
    var to by mutableStateOf<Long?>(null); private set
    /** Milliseconds that were really watched. */
    var watched = 0L; private set

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(playbackState: Int) { if (player.duration != C.TIME_UNSET) length = player.duration }
            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.isEmpty) return
                hasPicture = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
                // A picture that the phone cannot decode would stay black while the sound plays.
                tracks.groups.firstOrNull { !it.isSupported && (it.type == C.TRACK_TYPE_VIDEO || it.type == C.TRACK_TYPE_AUDIO) }?.let { problem = Unplayable(name(it.getTrackFormat(0))) }
            }
            override fun onPlayerError(error: PlaybackException) {
                val gone = error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND || error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION
                problem = Unplayable(problem?.codec ?: (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.let(::name), gone)
            }
        })
        player.setMediaItem(MediaItem.fromUri(uri)); player.prepare()
    }
    private fun name(f: Format): String = when (f.sampleMimeType) {
        MimeTypes.VIDEO_H265 -> "H.265 (HEVC)"; MimeTypes.VIDEO_AV1 -> "AV1"; MimeTypes.VIDEO_VP9 -> "VP9"; MimeTypes.VIDEO_VP8 -> "VP8"; MimeTypes.VIDEO_MP4V -> "MPEG-4 Part 2"; MimeTypes.VIDEO_MPEG2 -> "MPEG-2"; MimeTypes.VIDEO_H264 -> "H.264" + (f.codecs?.let { " ($it)" } ?: ""); MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
        MimeTypes.AUDIO_AC3 -> "AC-3"; MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3"; MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"; MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        else -> f.codecs ?: f.sampleMimeType?.substringAfter('/') ?: "?"
    }

    fun toggle() { if (playing) player.pause() else { if (player.playbackState == Player.STATE_ENDED) seek(from ?: 0); player.play() } }
    fun pause() = player.pause()
    fun seek(ms: Long) { val t = ms.coerceIn(0, length.coerceAtLeast(0)); player.seekTo(t); at = t }
    fun faster() { speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]; player.setPlaybackSpeed(speed) }
    /** First tap the start, second tap the end, third tap off. */
    fun loop() { if (from == null) from = at else if (to == null && at > from!! + 500) { to = at; seek(from!!) } else { from = null; to = null } }
    suspend fun follow() {
        while (true) {
            if (length <= 0 && player.duration != C.TIME_UNSET) length = player.duration
            if (playing) { val now = player.currentPosition; if (now > at) watched += (now - at).coerceAtMost(1_000); at = now; val end = to; if (end != null && (now >= end || now < (from ?: 0) - 1_000)) seek(from ?: 0) }
            delay(100)
        }
    }
    companion object { val SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f) }
}

/** A player that lives as long as it is on the screen, and is quiet when the app is left. @param onDone gets the milliseconds that were watched */
@Composable
fun rememberClip(uri: Uri?, onDone: (Long) -> Unit = {}): Clip? {
    val context = LocalContext.current; val clip = remember(uri) { uri?.let { Clip(context, it) } } ?: return null
    DisposableEffect(clip) { onDispose { onDone(clip.watched); clip.player.release() } }
    LifecycleStartEffect(clip) { onStopOrDispose { clip.pause() } }
    LaunchedEffect(clip) { clip.follow() }
    return clip
}

/** The picture, or the reason why there is none. Never an empty black box. */
@OptIn(UnstableApi::class)
@Composable
internal fun ClipPicture(clip: Clip, modifier: Modifier = Modifier) {
    val p = clip.problem
    if (p != null) return Box(modifier.fillMaxWidth().background(App.colors.surface).padding(20.dp), contentAlignment = Alignment.Center) { Words(if (p.gone) tr(R.string.iv_file_gone) else p.codec?.let { tr(R.string.iv_codec_missing, it) } ?: tr(R.string.iv_cannot_open), align = TextAlign.Center) }
    // Up to Android 11 the place for a film clears everything that was drawn around it, unless it is clipped.
    if (clip.hasPicture != false) Box(modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(16f / 9f, matchHeightConstraintsFirst = false).clipToBounds().background(Color.Black)) { ContentFrame(clip.player, Modifier.fillMaxSize()) }
    else Box(modifier.fillMaxWidth().height(72.dp).background(App.colors.surface), contentAlignment = Alignment.Center) { Words(tr(R.string.iv_sound_only)) }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipControls(clip: Clip, marks: List<TimeMark> = emptyList()) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (marks.isNotEmpty() && clip.length > 0) TimeLine(clip, marks)
    val place = tr(R.string.iv_place, clock(clip.at), clock(clip.length)).toString(); val name = tr(R.string.iv_place_name).toString()
    Slider(clip.at.toFloat(), { clip.seek(it.toLong()) }, Modifier.fillMaxWidth().semantics { contentDescription = name; stateDescription = place }, valueRange = 0f..clip.length.coerceAtLeast(1).toFloat())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(R.drawable.iv_ic_rewind, tr(R.string.iv_back_5)) { clip.seek(clip.at - 5_000) }
        val act = tr(if (clip.playing) R.string.iv_pause else R.string.iv_play).toString(); FilledIconButton(clip::toggle, Modifier.size(52.dp)) { Icon(painterResource(if (clip.playing) UiR.drawable.ic_pause else UiR.drawable.ic_play), act) }
        IconAction(R.drawable.iv_ic_forward, tr(R.string.iv_forward_5)) { clip.seek(clip.at + 5_000) }
        Words("${clock(clip.at)} / ${clock(clip.length)}", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Chip(tr(R.string.iv_speed, "%s".format(clip.speed).removeSuffix(".0")), clip.speed != 1f) { clip.faster() }
        Chip(if (clip.from == null) tr(R.string.iv_loop) else if (clip.to == null) tr(R.string.iv_loop_from, clock(clip.from!!)) else tr(R.string.iv_loop_on, clock(clip.from!!), clock(clip.to!!)), clip.from != null) { clip.loop() }
    }
}

/** Marks above the slider. Each kind has a shape of its own. The list below the player names them one by one. */
@Composable
private fun TimeLine(clip: Clip, marks: List<TimeMark>) {
    val c = App.colors
    Canvas(Modifier.fillMaxWidth().height(28.dp).pointerInput(marks, clip.length) { detectTapGestures { p -> val t = p.x / size.width * clip.length; marks.minByOrNull { kotlin.math.abs(it.start - t) }?.let { clip.seek((it.start - 500).coerceAtLeast(0)) } } }) {
        val y = size.height / 2; drawLine(c.outline, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        for (m in marks) { val x = m.start.toFloat() / clip.length * size.width; if (m.kind == MarkKind.PAUSE) drawRect(c.outline.copy(alpha = 0.55f), Offset(x, y - 5.dp.toPx()), Size(((m.end - m.start).toFloat() / clip.length * size.width).coerceAtLeast(3f), 10.dp.toPx())) else drawMark(m.kind, Offset(x, y), 6.dp.toPx(), if (m.kind.noticed) c.warn else if (m.kind == MarkKind.NOTE) c.good else c.accent) }
    }
}
private fun DrawScope.drawMark(kind: MarkKind, at: Offset, r: Float, color: Color) {
    fun shape(p: List<Offset>) = Path().apply { p.forEachIndexed { i, o -> if (i == 0) moveTo(at.x + o.x * r, at.y + o.y * r) else lineTo(at.x + o.x * r, at.y + o.y * r) }; close() }
    when (kind) {
        MarkKind.PAUSE -> drawRect(color, Offset(at.x - r, at.y - r * 0.6f), Size(2 * r, r * 1.2f))
        MarkKind.FILLER -> drawCircle(color, r * 0.75f, at)
        MarkKind.NOTE -> drawPath(shape(listOf(Offset(0f, -1f), Offset(1f, 0f), Offset(0f, 1f), Offset(-1f, 0f))), color)
        MarkKind.FACE_OUT -> drawCircle(color, r, at, style = Stroke(r * 0.4f))
        MarkKind.MULTI_FACE -> { drawCircle(color, r * 0.7f, at - Offset(r * 0.6f, 0f), style = Stroke(r * 0.35f)); drawCircle(color, r * 0.7f, at + Offset(r * 0.6f, 0f), style = Stroke(r * 0.35f)) }
        MarkKind.APP_LEFT -> drawPath(shape(listOf(Offset(-1f, 1f), Offset(0f, -1f), Offset(1f, 1f))), color)
        MarkKind.SCREEN_OFF -> drawRect(color, at - Offset(r * 0.85f, r * 0.85f), Size(r * 1.7f, r * 1.7f))
    }
}
/** The same shape in front of a line of text. */
@Composable
internal fun MarkSign(kind: MarkKind) { val color = if (kind.noticed) App.colors.warn else if (kind == MarkKind.NOTE) App.colors.good else if (kind == MarkKind.PAUSE) App.colors.outline else App.colors.accent; Canvas(Modifier.size(20.dp)) { drawMark(kind, center, 6.dp.toPx(), color) } }
