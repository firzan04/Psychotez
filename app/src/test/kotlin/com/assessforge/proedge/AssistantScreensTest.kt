package com.assessforge.proedge

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.media.InterviewJson
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask
import id.psychotez.ai.LiveWire
import id.psychotez.interview.InterviewFormats
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.Transcript
import id.psychotez.progress.InterviewTakeRow
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The pages for models, and the places in the app where one may say something. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class AssistantScreensTest {
    @get:Rule(order = 0) val stage = Stage()
    @get:Rule(order = 1) val models = Models()
    @get:Rule(order = 2) val first = Prepared()
    @get:Rule(order = 3) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "m-") { test.methodName } }
    private val parts get() = first.parts; private val dao get() = parts.progress().interview()
    private fun takes(): List<InterviewTakeRow> = runBlocking { dao.takes().first().sortedBy { it.createdAt } }
    private fun InterviewTakeRow.text() = transcriptJson?.let { InterviewJson.decodeFromString(Transcript.serializer(), it) }
    private fun Walker<MainActivity>.hub() { tapButton("More"); tapButton("Choose the models"); waitFor("The app works without any of this") }
    private fun Walker<MainActivity>.write(text: String) { waitFor(hasSetTextAction()); app.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(text); app.waitForIdle() }

    @Test fun nothingInstalled() = walk.through { hub(); picture("empty"); waitFor("No model is installed"); picture("empty-2"); tap("Solve a question without the key"); waitFor("Nowhere"); picture("places"); tap("Claude"); waitFor("The key for Claude is missing"); tapButton("Choose a model"); waitFor("Qwen3.5 2B") }

    @Test fun aModelOnThePhone() = walk.through {
        runBlocking { models.install(parts) }; hub(); waitFor("Try it out to see how fast it is here"); tapButton("Try it out"); waitFor("Both test explanations were good"); waitFor("Writes 9.0 pieces"); picture("phone"); tapButton("Start the check"); waitFor("Not passed"); picture("rater")
    }

    /** First the notices, then the key, and a word from the provider about it. */
    @Test fun aKey() = walk.through {
        runBlocking { parts.models().save(parts.models().now.value.let { m -> m.copy(providers = m.providers.mapValues { it.value.copy(base = models.base) }) }) }; models.says(Models.error(401)); hub(); waitFor("With your own API key"); tapButton("Add a key"); waitFor("has no free tier"); picture("key-notices"); assertFalse(sees("Save and try it")); tapButton("I have read both")
        write("two words"); tapButton("Save and try it"); waitFor("does not look like a key"); write(Models.KEY); picture("key-typed"); tapButton("Save and try it"); waitFor("Claude does not accept the key"); waitFor("It ends in WXYZ"); assertFalse(sees(Models.KEY))
        models.says(Models.names("claude-sonnet-5-6")); tapButton("Try it"); waitFor("The key works"); waitFor("no longer offers Claude Opus 5.6"); picture("key-works"); tap("Claude Sonnet 5.6"); until("the choice is saved") { runBlocking { parts.aiSettings().now() }.models[AiPlace.CLAUDE] == "claude-sonnet-5-6" }
        tapButton("Open the list"); waitFor("The app uses this list"); picture("list"); app.onNode(hasContentDescription("Change Claude Haiku 5.5")).performClick(); waitFor("Name for requests"); picture("list-form"); back(); waitFor("What it costs")
        tapButton("Delete the key"); waitFor("Delete this key?"); tapButton("Delete"); waitFor("API key"); assertFalse(runBlocking { parts.keys().has(AiPlace.CLAUDE) })
    }
    @Test fun gemini() = walk.through {
        runBlocking { models.connect(parts, AiPlace.GEMINI); parts.aiSettings().change { it.copy(geminiPaid = false) } }; hub(); waitFor("It ends in WXYZ"); waitFor("Costs this month"); picture("costs"); tapButton("Change"); waitFor("Google may use this text"); waitFor("Only with a paid key"); tap("This key belongs to a project with billing"); until("the choice is saved") { runBlocking { parts.aiSettings().now() }.geminiPaid }; app.waitForIdle(); tap("Spoken interview with Gemini"); until("the choice is saved") { runBlocking { parts.aiSettings().now() }.live }; picture("gemini")
    }
    @Test fun aComputerAtHome() = walk.through {
        models.leadsTo = mapOf("far.example" to "8.8.8.8"); hub(); tapButton("Connect a computer"); write("far.example"); tapButton("Look for models"); waitFor("outside your network"); picture("home-far"); models.says(Models.names("big-model", "small-model"), Models.home("{\"t\":\"A shop sells three pencils for 12 dollars. What do 5 pencils cost?\"}"))
        write("pc.local:${models.server.port}"); tapButton("Look for models"); tap("big-model"); waitFor("It works."); picture("home"); tapButton("Forget this computer"); until("the choice is saved") { runBlocking { parts.aiSettings().now() }.home == null }
    }

    /** After a wrong answer in free practice: a button, the work, the text, and a way to say that it is wrong. */
    @Test fun anExplanation() = walk.through {
        runBlocking { models.install(parts) }; tapButton("More"); tap("Open library"); tap("questions ready"); tap("Practise this section"); var tries = 0; while (true) { waitFor("Question "); answerSomething(); tapButton("Check"); waitFor("Next"); if (sees("Explain this to me") || ++tries > 2) break; tapButton("Next") }
        waitFor("Explain this to me"); picture("explain-button"); models.phone.slowMs = 1_500; tapButton("Explain this to me"); waitFor("Qwen3.5 2B is writing"); picture("explain-work"); waitFor("Why the key is right"); waitFor("It can be wrong"); picture("explain"); tapButton("This text is wrong"); waitFor("Explain this to me")
        models.phone.slowMs = 0; models.phone.writes = { Models.explained(it, right = "It is simple, because 90 / 600 = 0.5.") }; tapButton("Explain this to me"); waitFor("so it is not shown"); picture("explain-hidden"); tapButton("Close"); waitFor("Explain this to me")
    }

    private fun Walker<MainActivity>.voice(lead: String) { tapButton("Practise"); tap("In front of the camera or by voice"); tap("Voice interview"); waitFor("Who asks after an answer"); tapButton(lead); pass(9) }
    private fun Walker<MainActivity>.begin() { tapButton("Start"); waitFor("Question 1 of"); pass(1); tapButton("Start") }
    private fun answer() { stage.microphone.talking = true; Thread.sleep(200); stage.microphone.talking = false }

    /** The model asks about what was said. When it says nothing useful, the prepared question comes instead, with a word about it. */
    @Test fun aQuestionAboutTheAnswer() = walk.through {
        runBlocking { models.install(parts); parts.aiSettings().change { c -> c.copy(phone = mapOf("llm-qwen3.5-2b" to com.assessforge.proedge.core.ai.PhoneFacts(1_000, 60.0, 9.0))) }; parts.interviews().keepFormat(InterviewFormats.voice.copy(questions = 2)) }; stage.ears.said = listOf("I led the small team and we checked every pump twice before the plant went back.")
        voice("A model"); waitFor("Nothing leaves the phone"); picture("lead-model"); begin(); pass(12); waitFor("Your turn"); models.phone.slowMs = 1_200; answer(); waitFor("The model is thinking"); picture("thinking"); waitFor("What did you decide yourself?"); pass(12); waitFor("Your turn"); picture("asked"); answer(); waitFor("Question 2 of 2"); assertEquals("What did you decide yourself?", takes()[1].text()!!.asked); assertNull(takes()[0].text()?.asked)
        models.phone.slowMs = 0; models.phone.writes = { "Question: Are you married, and does your wife like this job?" }; pass(12); waitFor("Your turn"); answer(); waitFor("This one was written before"); picture("spare"); pass(12); waitFor("Your turn"); answer(); waitFor("The interview"); assertEquals(4, takes().size)
        runBlocking { parts.transcripts().readAll {} }; assertEquals("What did you decide yourself?", takes()[1].text()!!.asked); tap("What did you decide yourself?"); waitFor("A model asked this question"); picture("take-asked"); runBlocking { assertTrue(parts.database().ai().refs().contains(takes()[0].takeId)); parts.interviews().deleteTake(takes()[0]); assertFalse(parts.database().ai().refs().any { it !in takes().map { t -> t.takeId } }) }
    }

    /** One answer, rated by a model. It points at sentences, and the user's own marks stay above it. */
    @Test fun aRating() = walk.through {
        runBlocking { models.install(parts); parts.aiSettings().change { c -> c.copy(raters = mapOf("PHONE:llm-qwen3.5-2b" to com.assessforge.proedge.core.ai.RaterFacts(5, 5, 1))) }; parts.interviews().keepFormat(InterviewFormats.voice.copy(questions = 1)) }; stage.ears.said = listOf("In May our pump stopped during the night, and I led the small team. I changed the seal and wrote a list for the next shift.")
        tapButton("Practise"); tap("In front of the camera or by voice"); tap("Voice interview"); pass(9); begin(); pass(12); waitFor("Your turn"); answer(); waitFor("One more question"); pass(12); waitFor("Your turn"); answer(); waitFor("The interview"); runBlocking { parts.transcripts().readAll {} }
        tap("take 1"); waitFor("Your own rating"); tapButton("Let a model rate this answer"); waitFor("What a model sees in this answer"); waitFor("Situation: 5 of 5"); waitFor("One thing to improve"); waitFor("has not been compared with real interviewers"); picture("rating"); tapButton("What would they ask next?"); waitFor("The next question could be"); picture("next-question"); assertNull("the user's own marks are not touched", runBlocking { dao.ratings(takes()[0].takeId).first() }.firstOrNull())
    }

    // ---------- Gemini Live ----------
    /** A server that speaks like Google's. Each sentence of the interviewer comes as sound, text and the end of the turn. */
    private inner class Interviewer(private val cutAfter: Int = Int.MAX_VALUE) : WebSocketListener() {
        val got = CopyOnWriteArrayList<String>(); private var said = 0; private var loud = false; private var quiet = 0; @Volatile var line: WebSocket? = null
        override fun onOpen(webSocket: WebSocket, response: Response) { line = webSocket }
        private fun say(s: WebSocket) {
            if (said == cutAfter) { s.cancel(); return }; val all = Regex("^\\d+\\. (.*)$", RegexOption.MULTILINE).findAll(got.first().replace("\\n", "\n").substringBefore("\"}]}")).map { it.groupValues[1] }.toList()
            val text = if (said % 2 == 1) "And what was your own part in number ${said / 2 + 1}?" else all.getOrNull(said / 2) ?: "Thank you for your time."
            said++; s.send("""{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm;rate=24000","data":"${Base64.getEncoder().encodeToString(ByteArray(4_800))}"}}]},"outputTranscription":{"text":"${text.replace("\"", "'")}"}}}"""); s.send("""{"serverContent":{"turnComplete":true}}""")
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            when {
                "\"setup\"" in text -> { got += text; webSocket.send("""{"setupComplete":{}}""") }
                "\"text\"" in text -> say(webSocket)
                "\"audio\"" in text -> { val pcm = Base64.getDecoder().decode(Regex("\"data\":\"([^\"]*)\"").find(text)!!.groupValues[1]); val now = pcm.indices.step(2).any { i -> kotlin.math.abs((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)) > 3_000 }; if (now) { loud = true; quiet = 0 } else if (loud && ++quiet > 15) { loud = false; webSocket.send("""{"serverContent":{"inputTranscription":{"text":"I changed the seal myself."}}}"""); say(webSocket) } }
            }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
    }
    private fun live(s: Interviewer) { runBlocking { models.connect(parts, AiPlace.GEMINI); parts.aiSettings().change { it.copy(live = true) }; parts.interviews().keepFormat(InterviewFormats.voice.copy(questions = 2)) }; models.says(MockResponse.Builder().webSocketUpgrade(s).build()) }

    @Test fun geminiLeads() = walk.through {
        val s = Interviewer(); live(s); voice("Gemini, by voice"); waitFor("Your voice goes to Google"); picture("lead-live"); begin(); waitFor("Your turn"); stage.microphone.talking = true; Thread.sleep(100); picture("live"); stage.microphone.talking = false
        waitFor("And what was your own part in number 1?"); answer(); waitFor("Question 2 of 2"); answer(); waitFor("in number 2?"); answer(); waitFor("The interview"); assertEquals(listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1), takes().map { it.place to it.followUp }); assertTrue(takes().all { it.end == TakeEnd.GOOD && it.mediaId != null })
        val t = takes()[1].text()!!; assertEquals("And what was your own part in number 1?", t.asked); assertEquals("I changed the seal myself.", t.text); assertTrue(models.speaker.bytes >= 4 * 4_800); runBlocking { parts.transcripts().readAll {} }; takes()[1].let { assertEquals("I changed the seal myself.", it.text()!!.text); assertEquals("And what was your own part in number 1?", it.text()!!.asked); assertTrue(it.text()!!.speech.isNotEmpty()); assertNotNull(it.factsJson) }
        assertEquals("the key stands only in the address", LiveWire.PATH, models.requests.single().url.encodedPath); assertTrue(runBlocking { parts.desk().spending().first() }.single().usdEstimate > 0); tap("And what was your own part in number 1?"); waitFor("A model asked this question"); picture("live-take")
    }
    /** The line is cut after the first answer: what was said is kept, and the app asks on. */
    @Test fun theLineIsCut() = walk.through {
        val s = Interviewer(cutAfter = 1); live(s); voice("Gemini, by voice"); begin(); waitFor("Your turn"); answer(); waitFor("The line to Gemini is cut"); picture("live-cut"); assertEquals(1, takes().size); waitFor("One more question about your answer"); pass(12); waitFor("Your turn"); answer(); waitFor("Question 2 of 2"); assertEquals(1, models.requests.size); assertEquals(listOf(0 to 0, 0 to 1), takes().map { it.place to it.followUp })
    }
    @Test fun aLiveLimit() = walk.through { live(Interviewer()); runBlocking { parts.aiSettings().change { it.copy(monthlyUsd = 0.0) } }; voice("Gemini, by voice"); tapButton("Start"); waitFor("Your limit for this month is reached"); assertTrue(models.requests.isEmpty()) }
}

/** The same pages on a small phone with the largest text, in Indonesian and in the dark. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargeAssistantTest {
    @get:Rule(order = 0) val models = Models()
    @get:Rule(order = 1) val first = Prepared { models.install(it); models.connect(it, AiPlace.CLAUDE, AiTask.EXPLAIN) }
    @get:Rule(order = 2) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "ml-") { test.methodName } }

    @Test fun pages() = walk.through {
        tapButton("Lainnya"); tap("Pilih model"); picture("hub"); waitFor("Model di HP"); picture("phone"); waitFor("Biaya bulan ini"); picture("costs"); tapButton("Ubah"); picture("key"); waitFor("Claude Haiku 5.5"); picture("key-models")
    }
    @Test fun anExplanation() = walk.through {
        tapButton("Lainnya"); tap("Buka perpustakaan"); tap("soal siap"); tap("Latihan bagian ini"); var tries = 0; while (true) { waitFor("Soal "); answerSomething("Cek"); tapButton("Cek"); waitFor(hasText("Lanjut") or hasText("Lihat hasilnya")); waitFor(hasText("Belum tepat") or hasText("Benar")); if (sees("Belum tepat") || ++tries > 2) break; tapButton("Lanjut") }
        // The questions come in any order, and the app shows only what leads to the key of this one.
        val step = when { sees("600") -> "90 / 600 = 15%"; sees("225") -> "240 - 36 = 204"; else -> "250 x 0,80 = 200" }
        models.says(Models.claude(Models.explained("Jawabannya keluar dari hitungan di langkah terakhir.", listOf(step), rule = "Persen selalu dihitung dari nilai awal.", wrong = "Itu bukan hasil dari hitungannya.", drill = "Latihan persen dengan angka kecil dulu.")))
        tap("Jelaskan"); waitFor("Claude Opus 5.6"); picture("explain"); waitFor("Kenapa"); picture("explain-2")
    }
}
