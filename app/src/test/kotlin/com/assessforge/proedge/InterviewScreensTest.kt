package com.assessforge.proedge

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.media.CameraState
import com.assessforge.proedge.core.media.InterviewJson
import com.assessforge.proedge.core.media.WavFile
import id.psychotez.content.model.Lang
import id.psychotez.interview.AnswerFacts
import id.psychotez.interview.FaceBox
import id.psychotez.interview.InterviewFormat
import id.psychotez.interview.InterviewFormats
import id.psychotez.interview.MarkKind
import id.psychotez.interview.OwnPrompts
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.TimeMark
import id.psychotez.progress.ExamPartRow
import id.psychotez.progress.ExamPlanRow
import id.psychotez.progress.InterviewMode
import id.psychotez.progress.InterviewRunRow
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.TranscriptState
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** Interviews with a camera and a microphone that stand in for the real ones. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class InterviewScreensTest {
    @get:Rule(order = 0) val stage = Stage()
    @get:Rule(order = 1) val first = Prepared()
    @get:Rule(order = 2) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "i-") { test.methodName } }
    private val dao get() = first.parts.progress().interview(); private val store get() = first.parts.interviews()
    private fun takes(): List<InterviewTakeRow> = runBlocking { dao.takes().first().sortedBy { it.createdAt } }
    private fun InterviewTakeRow.seen() = InterviewJson.decodeFromString(ListSerializer(TimeMark.serializer()), eventsJson)
    private fun read() = runBlocking { first.parts.transcripts().readAll {} }

    private fun Walker<MainActivity>.hub() { tapButton("Practise"); tap("In front of the camera or by voice"); waitFor("Practise in front of the camera") }
    private fun Walker<MainActivity>.button(name: String) { val b = hasContentDescription(name); waitFor(b); app.onNode(b).performClick(); app.waitForIdle() }
    /** Goes to the camera with an own version of a format. */
    private fun Walker<MainActivity>.studio(f: InterviewFormat) { runBlocking { store.keepFormat(f) }; hub(); tap(f.title.en); tapButton("To the camera"); waitFor("If a call comes in"); tapButton("Start") }
    private fun Walker<MainActivity>.film(seconds: Int) { tapButton("Record now"); waitFor("REC"); pass(seconds); tapButton("Finish"); pass(1); waitFor("Length:") }

    /** The whole way: rules, permission, notes, recording, a second take, and everything that can be learned from it. */
    @Test fun video() = walk.through {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(android.Manifest.permission.CAMERA)
        runBlocking { store.keepFormat(InterviewFormats.of("int-train").copy(questions = 1)) }
        hub(); picture("hub"); tap("Free practice"); waitFor("To the camera"); picture("brief"); tapButton("Change the rules"); waitFor("Back to the original"); picture("change"); tapButton("To the camera")
        waitFor("The app needs the camera and the microphone"); picture("allow"); stage.allow(); app.activityRule.scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED); waitFor("Your notes stay visible"); picture("intro"); tapButton("Start")
        waitFor("Record now"); type("the pump, two days"); picture("prepare"); tapButton("Record now"); waitFor("REC"); pass(5); stage.camera.faces(); pass(4); stage.camera.faces(Stage.FACE); waitFor("REC"); assertTrue(sees("the pump, two days")); picture("recording"); tapButton("Finish"); pass(1)
        waitFor("Length:"); picture("take"); tapButton("Repeat"); film(12); assertEquals(listOf(1, 2), takes().map { it.takeNo }); assertEquals(listOf(MarkKind.FACE_OUT), takes()[0].seen().map { it.kind }); assertEquals("the pump, two days", takes()[1].notes)
        tapButton("To the recordings"); waitFor("The interview"); waitFor("take 1"); read(); waitFor("words a minute"); picture("run"); assertTrue(takes().all { it.transcriptState == TranscriptState.DONE })

        tap("take 2"); waitFor("What you said"); picture("answer"); waitFor("We checked every pump twice"); picture("answer-text")
        button("Correct sentence 1"); waitFor("Correct the text"); val line = takes()[1].transcriptJson!!; app.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("The the plan was back after two days."); tapButton("Save"); app.waitUntil(10_000) { takes()[1].transcriptJson != line }
        tapButton("Mark a filler word"); tapButton("Write a note here"); waitFor("Note at"); app.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Look up here"); tapButton("Save"); waitFor("Look up here"); picture("answer-marks")
        waitFor("Your own rating"); tap("What do 1 to 5 mean?"); tapButton("4"); picture("answer-rate"); tap("With "); waitFor("Compare two takes"); picture("compare"); back()
        tapButton("Delete this answer"); waitFor("Delete this answer?"); picture("delete"); tapButton("Delete"); waitFor("The interview"); assertEquals(1, takes().size)
        back(); tapButton("All recordings and space"); waitFor("The recordings take"); tapButton("Choose recordings to delete"); picture("recordings"); tap("Question 1, take 1"); tapButton("Delete 1 recording"); tapButton("Delete")
        app.waitUntil(10_000) { runBlocking { store.media.all.first() }.isEmpty() }; assertNotNull(takes().single().factsJson)
    }

    /** A strict format: the clock starts the recording and ends it, notes are gone, and the one new take is used up. */
    @Test fun strict() = walk.through {
        studio(InterviewFormats.of("int-hirevue").copy(questions = 2, prepareSeconds = 15, answerSeconds = 60)); type("secret"); pass(8); picture("countdown"); pass(8); waitFor("REC"); assertFalse(sees("secret")); pass(52); waitFor("seconds left"); picture("last-seconds"); pass(8)
        waitFor("New takes left: 1"); assertEquals(60_000f, takes().single().answerMs.toFloat(), 200f); tapButton("Repeat"); film(5); assertFalse(sees("Repeat")); tapButton("Next question"); waitFor("Question 2 of 2"); film(6)
        // Leaving in the middle keeps what is there, and the interview can go on later.
        button("Leave the test"); waitFor("What you have recorded is kept either way"); picture("leave"); tapButton("Leave and come back later"); waitFor("Practise in front of the camera"); assertEquals(3, takes().size)
    }

    /** A call comes in: the film ends, is kept, and the new take does not count. */
    @Test fun interrupted() = walk.through {
        studio(InterviewFormats.of("int-sova").copy(questions = 1)); tapButton("Record now"); waitFor("REC"); pass(7); app.activityRule.scenario.moveToState(Lifecycle.State.CREATED); pass(2); app.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); pass(1)
        waitFor("Interrupted."); waitFor("You can repeat it"); picture("interrupted"); takes().single().let { t -> assertEquals(TakeEnd.INTERRUPTED, t.end); assertTrue(t.seen().any { it.kind == MarkKind.APP_LEFT }); assertNotNull(t.mediaId) }
        tapButton("Repeat"); film(4); assertFalse(sees("Repeat")); assertEquals(TakeEnd.GOOD, takes().last().end)
    }

    /** No room before, no room in the middle, a file that does not play, and a phone that gives no sound. */
    @Test fun trouble() = walk.through {
        stage.free = 100_000_000; studio(InterviewFormats.of("int-train").copy(questions = 1)); waitFor("There is not enough space"); picture("no-space"); assertFalse(sees("Record now")); stage.free = 9_000_000_000; tapButton("I made room")
        stage.camera.fullAfter = 3_000; tapButton("Record now"); waitFor("REC"); pass(4); waitFor("The space ran out"); stage.camera.fullAfter = null; stage.free = 9_000_000_000; tapButton("Repeat"); assertEquals(TakeEnd.NO_SPACE, takes().last().end)
        stage.camera.silent = true; tapButton("Record now"); waitFor("REC"); pass(3); tapButton("Finish"); pass(1); waitFor("The phone recorded no sound"); stage.camera.silent = false; tapButton("Repeat")
        stage.broken = true; tapButton("Record now"); waitFor("REC"); pass(3); tapButton("Finish"); pass(1); waitFor("The recording does not play"); picture("broken"); assertEquals(1, runBlocking { store.media.all.first() }.size); assertEquals(1, store.media.folder.listFiles()!!.size)
    }

    @Test fun cameraInUse() = walk.through { stage.camera.opens = CameraState.IN_USE; hub(); tap("Free practice"); tapButton("To the camera"); waitFor("Another app is using the camera"); picture("in-use") }

    /** The phone closed the app in the middle of two recordings. One file plays, the other is gone. */
    @Test fun foundAgain() = walk.through {
        runBlocking {
            val f = InterviewFormats.of("int-train"); val prompts = OwnPrompts.all.take(3).map { it.id }; dao.save(InterviewRunRow("r", InterviewMode.VIDEO, f.id, InterviewJson.encodeToString(InterviewFormat.serializer(), f), prompts.joinToString("\",\"", "[\"", "\"]"), Lang.EN.name, 1_800_000_000_000, null, null))
            for (i in 0..1) dao.save(InterviewTakeRow("t$i", "r", prompts[i], i, 0, 1, "t$i", 0, 0, 180_000, null, TranscriptState.NONE, null, null, "[]", "", 1_800_000_000_000 + i))
            WavFile(store.media.folder.resolve("t0.mp4")).use { w -> repeat(200) { w.write(FloatArray(512) { 0.2f }) } }
        }
        hub(); waitFor("The app was closed during a recording"); picture("found"); assertEquals(listOf(TakeEnd.INTERRUPTED, TakeEnd.BROKEN), takes().map { it.end }); tapButton("OK"); waitFor("1 of 3 questions answered"); tapButton("Go on"); waitFor("Question 2 of 3")
    }

    /** The app asks, hears the answer end, asks once more, and goes on. Nine seconds pass until the app knows that this computer has no voice. A second passes before "Start", because the page before it has a button with the same word and goes away slowly. */
    @Test fun voice() = walk.through {
        runBlocking { store.keepFormat(InterviewFormats.voice.copy(questions = 2)) }; hub(); tap("Voice interview"); waitFor("The answer ends"); picture("voice-brief"); pass(9); tapButton("Start"); waitFor("Headphones work best"); pass(1); tapButton("Start")
        fun answer(real: Long = 200) { stage.microphone.talking = true; Thread.sleep(real); stage.microphone.talking = false }
        waitFor("The app is asking"); pass(12); waitFor("Your turn"); stage.microphone.talking = true; Thread.sleep(100); picture("voice"); stage.microphone.talking = false; waitFor("One more question about your answer"); assertEquals(TakeEnd.GOOD, takes().single().end)
        // Speaking while the app still asks: the answer begins at once.
        waitFor("The app is asking"); stage.microphone.talking = true; waitFor("Your turn"); answer(); waitFor("Question 2 of 2"); assertEquals(2, takes().size); assertTrue(takes()[1].answerMs > 2_000)
        // A call in between: the question comes again, and the part until then is kept.
        pass(12); waitFor("Your turn"); stage.microphone.talking = true; Thread.sleep(200); app.activityRule.scenario.moveToState(Lifecycle.State.CREATED); stage.microphone.talking = false; app.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); waitFor("Paused."); picture("voice-paused"); app.waitUntil(5_000) { takes().last().end == TakeEnd.INTERRUPTED }
        tapButton("Go on"); pass(12); waitFor("Your turn"); answer(); waitFor("One more question about your answer"); pass(12); waitFor("Your turn"); answer(); waitFor("The interview"); assertEquals(5, takes().size); read(); waitFor("words a minute"); tap("take 2"); waitFor("Sound only"); picture("voice-answer")
    }

    @Test fun noMicrophone() = walk.through { stage.microphone.taken = true; hub(); tap("Voice interview"); tapButton("Start"); waitFor("Headphones work best"); pass(1); tapButton("Start"); waitFor("The microphone does not answer"); picture("no-microphone"); assertTrue(takes().isEmpty()) }

    /** Without a speech pack there is no text, but there are pauses and loudness. */
    @Test fun noPack() = walk.through {
        stage.ears.pack = null; studio(InterviewFormats.of("int-train").copy(questions = 1)); film(9); tapButton("To the recordings"); read(); tap("take 1"); waitFor("the app needs a speech pack"); waitFor("Speech with a good loudness"); picture("no-pack")
        val f = InterviewJson.decodeFromString(AnswerFacts.serializer(), takes().single().factsJson!!); assertEquals(null, f.words); assertEquals(2, f.pauses); assertEquals(100, f.good); assertEquals(TranscriptState.FACTS, takes().single().transcriptState)
    }

    @Test fun getReady() = walk.through {
        hub(); tap("Is everything ready?"); waitFor("The camera works"); pass(4); waitFor("Your face is in the right place"); picture("ready")
        stage.camera.faces(FaceBox(0.05f, 0.3f, 0.35f, 0.6f)); waitFor("Move to the right"); stage.camera.faces(Stage.FACE, Stage.FACE); waitFor("More than one person"); stage.camera.faces(); waitFor("Nobody is in the picture")
        stage.microphone.talking = true; tapButton("Test my voice"); waitFor("Your voice has a good loudness"); stage.microphone.talking = false; tapButton("Test the room"); waitFor("The room is quiet enough"); waitFor("Identity card"); tap("Identity card"); picture("ready-sound")
        back(); tap("Mirror"); waitFor("Look at the camera above the screen"); picture("mirror")
    }

    /** Answers the file picker that the app has just opened. */
    private fun Walker<MainActivity>.pick(button: String, file: File) {
        tapButton(button); app.runOnUiThread { val phone = Shadows.shadowOf(app.activity); phone.receiveResult(phone.nextStartedActivityForResult.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))) }; app.waitForIdle()
    }
    @Test fun ownVideo() = walk.through {
        val folder = app.activity.cacheDir; val film = File(folder, "pump.mp4").apply { writeBytes(checkNotNull(InterviewScreensTest::class.java.getResourceAsStream("/hevc.mp4")).readBytes()) }
        val english = File(folder, "pump.en.srt").apply { writeText("1\n00:00:00,000 --> 00:00:02,000\nClose the valve first.\n\n2\n00:00:02,000 --> 00:00:04,000\nThen open the drain.\n") }
        val old = File(folder, "pump.id.srt").apply { writeBytes("1\n00:00:00,000 --> 00:00:02,000\nTutup katupnya, \u201cpelan\u201d.\n".toByteArray(charset("windows-1252"))) }
        hub(); tap("Your own video"); waitFor("only keeps the link"); picture("video-empty"); pick("Choose a file", film); waitFor("cannot decode H.265 (HEVC)"); picture("video-codec")
        pick("Add subtitles (.srt)", english); waitFor("Then open the drain."); pick("Add subtitles (.srt)", old); waitFor("Tutup katupnya, \u201cpelan\u201d."); picture("video-subtitles"); assertFalse("two files at most", sees("Add subtitles (.srt)"))
        button("Remove pump.en.srt"); waitFor("Add subtitles (.srt)"); assertFalse(sees("Then open the drain.")); pick("Add subtitles (.srt)", film); waitFor("pump.mp4 holds no subtitles"); picture("video-bad")
        pick("Choose another file", File(folder, "gone.mp4")); waitFor("no longer there"); pick("Choose another file", english); waitFor("cannot open this file"); picture("video-closed")
    }
    @Test fun dayBeforeTheTest() {
        val engine = first.parts.engine(); val opens = Instant.now().plus(Duration.ofHours(20)).toEpochMilli()
        runBlocking { engine.saveExam(ExamPlanRow("plan", "Morning test", opens, opens + 3_600_000, "Asia/Jakarta", oneSitting = true, clusterCode = null, resultAsked = false, updatedAt = 0), listOf(ExamPartRow("plan", 0, "shl-num", null, 20))) }
        walk.through { waitFor("Morning test"); picture("day-before"); tap("Check camera and sound"); waitFor("The camera works"); waitFor("Check these yourself") }
    }
    @Test fun scenes() = walk.through {
        hub(); tap("Workplace scenes"); waitFor("Short drawn scenes"); picture("stories"); val s = id.psychotez.interview.Story.all.first(); tap(s.title.en); waitFor("Scene 1 of"); picture("scene"); repeat(s.scenes.size) { tapButton("Next") }; waitFor(s.question.en); picture("scene-question")
        tapButton("What a strong answer does"); waitFor("Several answers can be good"); picture("scene-points"); tapButton("Answer in front of the camera"); waitFor("If a call comes in"); tapButton("Start"); waitFor(s.question.en)
    }
}

/** Small phone, Indonesian, the largest text, at night. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargeInterviewTest {
    @get:Rule(order = 0) val stage = Stage()
    @get:Rule(order = 1) val first = Prepared()
    @get:Rule(order = 2) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app, "il-") { "large" } }

    @Test fun through() = walk.through {
        runBlocking { first.parts.interviews().keepFormat(InterviewFormats.of("int-hirevue").copy(questions = 1)) }
        tapButton("Latihan"); tap("Di depan kamera atau lewat suara"); waitFor("Latihan di depan kamera"); picture("hub"); tap("Wawancara satu arah"); waitFor("Ke kamera"); picture("brief"); tapButton("Ke kamera"); waitFor("Kalau ada telepon masuk"); picture("intro"); tapButton("Mulai")
        waitFor("Rekam sekarang"); picture("prepare"); tapButton("Rekam sekarang"); pass(8); picture("recording"); tapButton("Selesai"); pass(1); waitFor("Panjang:"); picture("take"); tapButton("Lihat rekaman"); waitFor("Wawancaranya"); runBlocking { first.parts.transcripts().readAll {} }; picture("run")
        tap("rekaman ke-1"); waitFor("Yang kamu ucapkan"); picture("answer"); waitFor("Penilaianmu sendiri"); picture("rate"); back(); back(); waitFor("Latihan di depan kamera"); tap("Sudah siap semua?"); waitFor("Kameranya jalan"); picture("ready"); back(); tap("Adegan di tempat kerja"); tap(id.psychotez.interview.Story.all.first().title.id); waitFor("Adegan 1"); picture("scene"); back(); back()
        tap("Wawancara suara"); waitFor("Jawaban selesai"); picture("voice-brief"); tapButton("Mulai"); waitFor("Pertanyaan 1 dari 5"); tapButton("Mulai"); pass(12); waitFor("Giliranmu"); picture("voice")
    }
}
