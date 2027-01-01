package com.assessforge.proedge.feature.interview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.audio.SpeechResult
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.WhileAway
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.model.Lang
import id.psychotez.interview.InterviewFormats
import id.psychotez.interview.Mood
import id.psychotez.interview.Place
import id.psychotez.interview.Scene
import id.psychotez.interview.Shape
import id.psychotez.interview.Story
import id.psychotez.progress.InterviewMode
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Composable
fun StoriesScreen(go: InterviewNavigation) = ScreenFrame(tr(R.string.iv_stories_title), go::back) { modifier ->
    CardList(modifier) {
        item(key = "text") { Muted(tr(R.string.iv_stories_about)) }
        for (s in Story.all) item(key = s.id) { InfoCard(onClick = { go.story(s.id) }) { Words(s.title.shown(), weight = FontWeight.SemiBold); Muted(trCount(R.plurals.iv_scenes, s.scenes.size)) } }
    }
}

@HiltViewModel
class StoryModel @Inject constructor(saved: SavedStateHandle, private val audio: UnifiedAudioEngine, private val store: InterviewStore) : ViewModel() {
    val story = Story.all.first { it.id == saved["story"] }; private val mutablePlaying = MutableStateFlow(false); val playing: StateFlow<Boolean> = mutablePlaying.asStateFlow(); val begun = MutableStateFlow<String?>(null)
    private val mutableAt = MutableStateFlow(0); /** The scene on the screen. One past the last is the question. */ val at: StateFlow<Int> = mutableAt.asStateFlow(); private var job: Job? = null
    /** Plays from the scene on the screen to the question. Each line is spoken, or stays as long as it takes to read. */
    fun play(lang: Lang) {
        job?.cancel(); if (mutableAt.value >= story.scenes.size) mutableAt.value = 0; mutablePlaying.value = true
        job = viewModelScope.launch { try {
            val speaks = audio.canSpeak(voiceOf(lang))
            while (mutableAt.value < story.scenes.size) { val line = story.scenes[mutableAt.value].line.of(lang)
                if (!speaks) delay(Story.readingMillis(line)) else if (runCatching { audio.speak(line, voiceOf(lang)) }.getOrNull() !is SpeechResult.Spoken) delay(Story.readingMillis(line)) else delay(400)
                mutableAt.value++
            }
        } finally { mutablePlaying.value = false } }
    }
    fun stop() { job?.cancel(); audio.stop() }
    fun next() { stop(); mutableAt.value = (mutableAt.value + 1).coerceAtMost(story.scenes.size) }
    fun back() { stop(); mutableAt.value = (mutableAt.value - 1).coerceAtLeast(0) }
    fun film(lang: Lang) { viewModelScope.launch { begun.value = store.begin(InterviewFormats.of("int-train").copy(questions = 1), InterviewMode.VIDEO, lang, listOf(story.id)) } }
    override fun onCleared() = stop()
}

/** A drawn scene at the workplace, and then a question about it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryScreen(go: InterviewNavigation, model: StoryModel = hiltViewModel()) {
    val at by model.at.collectAsStateWithLifecycle(); val playing by model.playing.collectAsStateWithLifecycle(); val begun by model.begun.collectAsStateWithLifecycle(); val story = model.story; val lang = langOf(); var shown by rememberSaveable { mutableStateOf(false) }; var own by rememberSaveable { mutableStateOf("") }; var started by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (started == 0) { started = 1; model.play(lang) } }; LaunchedEffect(begun) { begun?.let { model.begun.value = null; go.studio(it) } }; WhileAway(model::stop) {}
    ScreenFrame(story.title.shown(), go::back) { modifier ->
        val scene = story.scenes.getOrNull(at)
        CardList(modifier) {
            if (scene != null) {
                item(key = "scene") { Stage(story, scene, Modifier.fillMaxWidth()) }
                item(key = "line") { InfoCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Words(story.figure(scene.speaker).name, color = App.colors.accent, weight = FontWeight.Bold); Words(scene.line.of(lang)); Muted(tr(R.string.iv_scene_of, at + 1, story.scenes.size)) } }
                item(key = "buttons") { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { if (playing) MainButton(tr(R.string.iv_pause), onClick = model::stop) else MainButton(tr(R.string.iv_play)) { model.play(lang) }; if (at > 0) SideButton(tr(R.string.iv_scene_back), onClick = model::back); SideButton(tr(R.string.iv_scene_next), onClick = model::next) } }
            } else {
                item(key = "question") { InfoCard { CardTitle(story.question.shown()); Muted(tr(R.string.iv_story_answer)); OutlinedTextField(own, { own = it }, Modifier.fillMaxWidth(), label = { Words(tr(R.string.iv_story_own)) }, minLines = 3); SideButton(tr(R.string.iv_story_film), Modifier.fillMaxWidth()) { model.film(lang) } } }
                item(key = "points") { if (!shown) MainButton(tr(R.string.iv_story_show), Modifier.fillMaxWidth()) { shown = true } else InfoCard { CardTitle(tr(R.string.iv_story_points)); for (p in story.points) Words("•  " + p.of(lang)); Muted(tr(R.string.iv_story_note)) } }
                item(key = "again") { SideButton(tr(R.string.iv_story_again), Modifier.fillMaxWidth()) { model.play(lang) } }
            }
        }
    }
}

/** A simple room and the people in it. Who speaks is larger and has a full colour. */
@Composable
internal fun Stage(story: Story, scene: Scene, modifier: Modifier = Modifier) {
    val dark = App.colors.dark; val name = tr(R.string.iv_scene_name, tr(scene.place.label), story.figure(scene.speaker).name, tr(scene.mood.label)).toString()
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(if (dark) Color(0xFF232B36) else Color(0xFFE6EDF5)).semantics { contentDescription = name }) {
        Canvas(Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(16f / 9f).padding(0.dp)) {
            room(scene.place, dark); val n = story.cast.size
            story.cast.forEachIndexed { i, f -> val speaks = f.id == scene.speaker; figure(f.shape, Offset(size.width * (i + 1f) / (n + 1f), size.height * 0.60f), size.height * if (speaks) 0.25f else 0.19f, COLOURS[i % COLOURS.size].let { if (speaks) it else it.copy(alpha = 0.55f) }, if (speaks) scene.mood else Mood.CALM, if (speaks) 1f else 0.6f) }
        }
    }
}
private val COLOURS = listOf(Color(0xFF2F7FD6), Color(0xFFD97A1E), Color(0xFF2E9E6B))
internal val Place.label: Int get() = when (this) { Place.WORKSHOP -> R.string.iv_place_workshop; Place.OFFICE -> R.string.iv_place_office; Place.MEETING_ROOM -> R.string.iv_place_meeting; Place.CORRIDOR -> R.string.iv_place_corridor; Place.SITE -> R.string.iv_place_site; Place.PHONE -> R.string.iv_place_phone }
internal val Mood.label: Int get() = when (this) { Mood.CALM -> R.string.iv_mood_calm; Mood.HURRIED -> R.string.iv_mood_hurried; Mood.WORRIED -> R.string.iv_mood_worried; Mood.ANNOYED -> R.string.iv_mood_annoyed; Mood.HAPPY -> R.string.iv_mood_happy; Mood.SAD -> R.string.iv_mood_sad }

private fun DrawScope.room(place: Place, dark: Boolean) {
    val w = size.width; val h = size.height; val line = if (dark) Color(0xFF6C7A8C) else Color(0xFF93A3B5); val fill = if (dark) Color(0xFF2E3845) else Color(0xFFD3DEEA); val pen = Stroke(h * 0.010f)
    fun box(x: Float, y: Float, bw: Float, bh: Float, filled: Boolean = true) { if (filled) drawRoundRect(fill, Offset(x * w, y * h), Size(bw * w, bh * h), CornerRadius(h * 0.015f)); drawRoundRect(line, Offset(x * w, y * h), Size(bw * w, bh * h), CornerRadius(h * 0.015f), style = pen) }
    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(line, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), h * 0.010f, StrokeCap.Round)
    drawRect(if (dark) Color(0xFF1B222B) else Color(0xFFCBD6E2), Offset(0f, h * 0.86f), Size(w, h * 0.14f))
    when (place) {
        Place.WORKSHOP -> { box(0.05f, 0.10f, 0.24f, 0.30f); for (i in 0..3) stroke(0.09f + i * 0.05f, 0.15f, 0.09f + i * 0.05f, 0.34f); box(0.72f, 0.52f, 0.24f, 0.05f); stroke(0.75f, 0.57f, 0.75f, 0.86f); stroke(0.93f, 0.57f, 0.93f, 0.86f); drawCircle(line, h * 0.06f, Offset(w * 0.84f, h * 0.20f), style = pen); drawCircle(line, h * 0.02f, Offset(w * 0.84f, h * 0.20f)) }
        Place.OFFICE -> { box(0.06f, 0.10f, 0.22f, 0.32f); stroke(0.17f, 0.10f, 0.17f, 0.42f); stroke(0.06f, 0.26f, 0.28f, 0.26f); box(0.72f, 0.14f, 0.22f, 0.24f); stroke(0.83f, 0.38f, 0.83f, 0.44f); box(0.68f, 0.44f, 0.30f, 0.04f) }
        Place.MEETING_ROOM -> { box(0.30f, 0.07f, 0.40f, 0.24f); stroke(0.35f, 0.25f, 0.43f, 0.17f); stroke(0.43f, 0.17f, 0.52f, 0.21f); stroke(0.52f, 0.21f, 0.64f, 0.11f); box(0.06f, 0.12f, 0.12f, 0.20f) }
        Place.CORRIDOR -> { stroke(0f, 0.06f, 0.30f, 0.24f); stroke(1f, 0.06f, 0.70f, 0.24f); box(0.30f, 0.24f, 0.40f, 0.62f); box(0.44f, 0.34f, 0.12f, 0.52f); box(0.07f, 0.30f, 0.11f, 0.56f); box(0.82f, 0.30f, 0.11f, 0.56f) }
        Place.SITE -> { stroke(0.10f, 0.86f, 0.17f, 0.10f); stroke(0.24f, 0.86f, 0.17f, 0.10f); for (i in 1..4) { val y = 0.10f + i * 0.15f; val d = 0.07f * (y - 0.10f) / 0.76f; stroke(0.17f - d, y, 0.17f + d, y) }; drawCircle(line, h * 0.07f, Offset(w * 0.86f, h * 0.17f), style = pen); box(0.74f, 0.56f, 0.22f, 0.30f); stroke(0.74f, 0.66f, 0.96f, 0.66f) }
        Place.PHONE -> { stroke(0.5f, 0.04f, 0.5f, 0.82f); drawArc(line, 200f, 140f, false, Offset(w * 0.45f, h * 0.06f), Size(w * 0.10f, h * 0.10f), style = pen); drawArc(line, 200f, 140f, false, Offset(w * 0.42f, h * 0.02f), Size(w * 0.16f, h * 0.16f), style = pen) }
    }
}

/** A head with a face, and shoulders below it. The shape tells the people apart without colour. */
private fun DrawScope.figure(shape: Shape, at: Offset, r: Float, colour: Color, mood: Mood, ink: Float) {
    val face = Color.White.copy(alpha = ink); val head = Offset(at.x, at.y - r * 0.55f); val h = r * 0.78f
    drawPath(Path().apply { moveTo(at.x - r, at.y + r * 1.35f); quadraticTo(at.x - r, at.y + r * 0.35f, at.x, at.y + r * 0.35f); quadraticTo(at.x + r, at.y + r * 0.35f, at.x + r, at.y + r * 1.35f); close() }, colour)
    when (shape) {
        Shape.ROUND -> drawCircle(colour, h, head)
        Shape.SQUARE -> drawRoundRect(colour, head - Offset(h * 0.9f, h * 0.9f), Size(h * 1.8f, h * 1.8f), CornerRadius(h * 0.3f))
        Shape.TRIANGLE -> drawPath(Path().apply { moveTo(head.x, head.y - h * 1.2f); lineTo(head.x + h * 1.15f, head.y + h * 0.85f); lineTo(head.x - h * 1.15f, head.y + h * 0.85f); close() }, colour)
    }
    val pen = h * 0.10f; val eye = Offset(h * 0.32f, 0f); val middle = head + Offset(0f, if (shape == Shape.TRIANGLE) h * 0.15f else -h * 0.08f)
    for (side in listOf(-1f, 1f)) { val e = middle + eye * side; drawCircle(face, h * 0.11f, e)
        val inner = e + Offset(-side * h * 0.16f, 0f); val outer = e + Offset(side * h * 0.16f, 0f); val brow = -h * 0.27f
        when (mood) { Mood.ANNOYED -> drawLine(face, outer + Offset(0f, brow - h * 0.05f), inner + Offset(0f, brow + h * 0.11f), pen, StrokeCap.Round); Mood.WORRIED, Mood.SAD -> drawLine(face, outer + Offset(0f, brow + h * 0.06f), inner + Offset(0f, brow - h * 0.10f), pen, StrokeCap.Round); Mood.HURRIED -> drawLine(face, outer + Offset(0f, brow - h * 0.06f), inner + Offset(0f, brow - h * 0.06f), pen, StrokeCap.Round); else -> Unit } }
    val m = middle + Offset(0f, h * 0.42f); val half = h * 0.30f; val style = Stroke(pen, cap = StrokeCap.Round)
    when (mood) {
        Mood.HAPPY -> drawArc(face, 15f, 150f, false, m - Offset(half, half * 0.9f), Size(half * 2, half * 1.5f), style = style)
        Mood.SAD, Mood.WORRIED -> drawArc(face, 200f, 140f, false, m - Offset(half * 0.9f, half * 0.2f), Size(half * 1.8f, half * 1.2f), style = style)
        Mood.ANNOYED -> drawLine(face, m - Offset(half * 0.8f, 0f), m + Offset(half * 0.8f, 0f), pen, StrokeCap.Round)
        Mood.HURRIED -> drawOval(face, m - Offset(half * 0.45f, half * 0.4f), Size(half * 0.9f, half * 0.95f))
        Mood.CALM -> drawArc(face, 35f, 110f, false, m - Offset(half * 0.8f, half * 0.7f), Size(half * 1.6f, half * 1.0f), style = style)
    }
}
