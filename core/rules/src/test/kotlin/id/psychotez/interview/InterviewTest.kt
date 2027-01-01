package id.psychotez.interview

import id.psychotez.content.model.Lang
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterviewTest {
    // ---------- turns ----------
    private fun run(end: Int, vararg parts: Pair<Boolean, Int>): List<TurnDetector.Event> { val d = TurnDetector(end); var f = 0; return parts.flatMap { (on, ms) -> List((ms + 16) / 32) { if (on) 0.9f else 0.05f } }.mapNotNull { d.push(f++, it) } + listOfNotNull(d.end()) }
    private val talk = arrayOf(false to 3000, true to 2000, false to 1000, true to 1500)

    @Test fun aPauseForThoughtDoesNotEndATurn() { assertEquals(1, run(1_400, *talk).count { it is TurnDetector.Event.Start }); assertEquals(2, run(750, *talk).count { it is TurnDetector.Event.Start }); assertEquals(2, run(750, *talk).count { it is TurnDetector.Event.End }) }
    @Test fun aKnockIsNoTurn() = assertTrue(run(750, false to 1000, true to 128, false to 2000).isEmpty())

    private fun tone(hz: Double, n: Int, rate: Int = SPEECH_RATE, level: Double = 0.5) = FloatArray(n) { (level * sin(2 * PI * hz * it / rate)).toFloat() }
    private fun SpeechCutter.feed(all: FloatArray, speech: (Int) -> Float): List<Piece> = all.indices.step(WINDOW).filter { it + WINDOW <= all.size }.flatMap { push(all.copyOfRange(it, it + WINDOW), speech(it)) } + end()

    /** "Please" after three seconds of fan noise: the detector hears it 200 ms late, and the soft P is still there. */
    @Test fun theFirstSoundIsKept() {
        val r = Random(3); val sound = FloatArray(6 * SPEECH_RATE) { (r.nextFloat() - 0.5f) * 0.01f }; val at = 3 * SPEECH_RATE; for (i in 0 until SPEECH_RATE) sound[at + i] += if (i < 3_200) 0.03f else 0.4f
        val pieces = SpeechCutter(1_400).feed(sound) { if (it in at + 3_200 until at + SPEECH_RATE) 0.95f else 0.02f }; val p = pieces.single()
        assertTrue("${p.startMs}", p.startMs <= 3_000); assertTrue("${p.endMs}", p.endMs in 4_000..4_300); val first = (at - p.startMs * 16).toInt(); assertEquals(sound[at + 10], p.samples[first + 10], 1e-6f)
    }
    @Test fun aLongSpeechIsCutWhereItIsQuiet() {
        val sound = tone(300.0, 70 * SPEECH_RATE); for (s in listOf(26, 51)) for (i in 0 until 2 * WINDOW) sound[s * SPEECH_RATE + i] = 0f
        val pieces = SpeechCutter(1_400).feed(sound) { 0.9f }; assertEquals(3, pieces.size); assertTrue(pieces.all { it.samples.size <= 28 * SPEECH_RATE }); assertTrue("${pieces[0].endMs}", pieces[0].endMs in 26_000..26_100)
        for ((a, b) in pieces.zipWithNext()) assertTrue("nothing is lost between two pieces", abs(a.endMs - b.startMs) <= 1); assertEquals(70_000.0, pieces.last().endMs.toDouble(), 250.0)
    }

    // ---------- sound ----------
    @Test fun anotherRate() {
        for (rate in listOf(8_000, 44_100, 48_000, 16_000)) {
            val r = Resampler(rate); val x = tone(440.0, rate * 2, rate); val y = ArrayList<Float>(); for (i in x.indices step 1_000) y += r.push(x.copyOfRange(i, minOf(x.size, i + 1_000))).toList(); y += r.end().toList()
            assertEquals("$rate", 2.0 * SPEECH_RATE, y.size.toDouble(), 30.0); val want = tone(440.0, y.size); val worst = (400 until y.size - 400).maxOf { abs(y[it] - want[it]) }; assertTrue("$rate: $worst", worst < 0.02)
        }
        // A tone of 10 kHz does not fit into 16,000 samples a second. It must be gone and not come back as 6 kHz.
        val r = Resampler(48_000); val y = r.push(tone(10_000.0, 48_000, 48_000)); assertTrue("${peakDb(y, 300, y.size - 300)}", peakDb(y, 300, y.size - 300) < -45)
    }
    @Test fun loudness() { assertEquals(-6.0f, peakDb(tone(200.0, 1_600, level = 0.5)), 0.1f); assertEquals(-9.0f, meanDb(tone(200.0, 1_600, level = 0.5)), 0.1f); assertEquals(Volume.QUIET, volume(-30f)); assertEquals(Volume.GOOD, volume(-12f)); assertEquals(Volume.LOUD, volume(-2f)); assertEquals(-90f, peakDb(FloatArray(10))) }

    // ---------- facts ----------
    @Test fun theExampleWith260Words() {
        val speech = listOf(Span(0, 40_000), Span(43_000, 80_000), Span(82_000, 120_000)); val t = Transcript(Lang.EN, "test", listOf(Said(0, 120_000, List(260) { "word$it" }.joinToString(" "))), speech)
        val f = answerFacts(120_000, 180_000, t, speech, 90); assertEquals(136, f.pace); assertEquals(2, f.pauses); assertEquals(3_000, f.longestPauseMs); assertEquals(67, f.used); assertEquals(0L, f.startMs); assertEquals(0, f.repeats)
    }
    @Test fun anAnswerWithoutWords() { val f = answerFacts(30_000, 60_000, null, emptyList(), null); assertNull(f.pace); assertNull(f.startMs); assertNull(f.fillerCount); assertEquals(50, f.used); assertNull(answerFacts(30_000, 60_000, Transcript(Lang.EN, "t", emptyList()), emptyList(), null).startMs) }
    @Test fun fillersAreALowerLimit() {
        fun n(t: String, l: Lang) = fillers(Said(0, 1_000, t), l).map { it.text }
        assertEquals(listOf("um", "uh"), n("Um, I was, uh, the leader.", Lang.EN)); assertEquals(emptyList<String>(), n("I like this album, and you know it.", Lang.EN)); assertEquals(listOf("like", "you know"), n("It was, like, late, you know.", Lang.EN))
        assertEquals(listOf("anu", "apa ya", "gitu"), n("Jadi anu, waktu itu apa ya saya telat gitu.", Lang.ID)); assertEquals(emptyList<String>(), n("Rasanya kayak pulang, begitu saja.", Lang.ID)); assertEquals(emptyList<String>(), n("The umbrella is here, err on the safe side.", Lang.EN))
    }
    @Test fun startsSaidTwice() { assertEquals(2, repeats("We went we went to the the office.")); assertEquals(0, repeats("It was very very late. Kadang kadang kami pulang.")); assertEquals(1, repeats("I think that I I know")) }
    @Test fun spansFromWindows() {
        val flags = List(10) { false } + List(40) { true } + List(5) { false } + List(20) { true } + List(60) { false } + List(30) { true }; val s = spans(flags); assertEquals(listOf(Span(320, 2_400), Span(4_320, 5_280)), s); assertEquals(listOf(Span(2_400, 4_320)), pauses(s))
        assertEquals(listOf(MarkKind.PAUSE, MarkKind.NOTE), marks(null, s, listOf(TimeMark(MarkKind.NOTE, 5_000))).map { it.kind })
    }
    @Test fun aCorrectionIsRemembered() { assertEquals("petro physics" to "petrophysics", learned("I work in petro physics now.", "I work in petrophysics now.")); assertNull(learned("one two three four five", "a completely different sentence of words")); assertEquals("Petrophysics is fun, petrophysics!", correct("Petro physics is fun, petro physics!", mapOf("petro physics" to "petrophysics"))); assertEquals("petroleum", correct("petroleum", mapOf("petro" to "x"))) }

    // ---------- faces and light ----------
    @Test fun steppingOutOfThePicture() {
        val w = FaceWatch(); for (t in 0L..20_000L step 100) w.push(t, when (t) { in 5_000..8_000 -> 0; in 10_000..11_000 -> 0; in 15_000..16_200 -> 2; else -> 1 })
        assertEquals(listOf(TimeMark(MarkKind.FACE_OUT, 5_000, 8_100), TimeMark(MarkKind.MULTI_FACE, 15_000, 16_300)), w.end(20_000))
        assertEquals(1, FaceWatch().apply { for (t in 0L..4_000L step 100) push(t, if (t < 1_000) 1 else 0) }.end(4_000).size)
    }
    @Test fun hints() {
        assertEquals(FaceHint.NOBODY, faceHint(emptyList())); assertEquals(FaceHint.CLOSER, faceHint(listOf(FaceBox(0.45f, 0.4f, 0.55f, 0.5f)))); assertEquals(FaceHint.LEFT, faceHint(listOf(FaceBox(0.6f, 0.3f, 0.9f, 0.6f)))); assertEquals(FaceHint.GOOD, faceHint(listOf(FaceBox(0.35f, 0.3f, 0.65f, 0.6f)))); assertEquals(FaceHint.TOO_MANY, faceHint(List(2) { FaceBox(0.3f, 0.3f, 0.6f, 0.6f) }))
        assertEquals(LightHint.DARK, lightHint(40f, 40f)); assertEquals(LightHint.BEHIND, lightHint(90f, 200f)); assertEquals(LightHint.GOOD, lightHint(120f, 130f)); assertEquals(LightHint.BRIGHT, lightHint(230f, 200f))
        val (m, r) = brightness({ i -> val x = i % 640; val y = i / 640; if (x in 160 until 480 && y in 120 until 360) 50 else 200 }, 640, 480, 640); assertEquals(50f, m, 0.01f); assertEquals(200f, r, 0.01f)
    }

    // ---------- runs and questions ----------
    @Test fun aTakeThatBrokeDoesNotCount() {
        var s = Studio(InterviewFormats.of("int-hirevue"), 2).start(); assertEquals(StudioPart.PREPARE, s.part); s = s.record().stopped().checked(TakeEnd.INTERRUPTED); assertTrue(s.mayRepeat); s = s.again(); assertEquals(0, s.used); assertEquals(2, s.take)
        s = s.record().stopped().checked(TakeEnd.GOOD); assertTrue(s.mayRepeat); s = s.again().record().stopped().checked(TakeEnd.GOOD); assertEquals(1, s.used); assertFalse(s.mayRepeat); assertEquals(s, s.again())
        s = s.next(); assertEquals(1, s.at); assertEquals(0, s.used); s = s.record().stopped().checked(TakeEnd.GOOD).next(); assertEquals(StudioPart.DONE, s.part)
        assertFalse(Studio(InterviewFormats.of("int-sova"), 1).start().record().stopped().checked(TakeEnd.GOOD).mayRepeat); assertEquals(s, s.start())
    }
    @Test fun spaceForThreeMinutes() = assertEquals(365_456_000L, spaceFor(180))
    @Test fun questionsAreComplete() {
        val all = OwnPrompts.all; assertEquals(40, all.size); assertEquals(40, all.map { it.id }.toSet().size); assertEquals(40, all.map { it.prompt.en }.toSet().size); assertEquals(mapOf(PromptKind.BEHAVIOUR to 20, PromptKind.MOTIVATION to 8, PromptKind.SITUATION to 8, PromptKind.TECHNICAL to 4), all.groupingBy { it.kind }.eachCount())
        assertTrue(all.filter { it.kind == PromptKind.BEHAVIOUR }.groupingBy { it.theme }.eachCount().values.all { it == 2 }); assertTrue(all.all { it.followUps.size == 2 && it.points.size == 5 }); assertEquals(6, Story.all.size); assertTrue(Story.all.all { s -> s.scenes.size >= 3 && s.points.size == 4 && s.scenes.all { c -> s.cast.any { it.id == c.speaker } } })
    }
    @Test fun noQuestionTwiceInTwoWeeks() {
        val used = HashMap<String, Long>(); var now = 1_800_000_000_000; val r = Random(4); val day = 86_400_000L
        repeat(6) { val p = pickPrompts(OwnPrompts.all, 6, used, now, r); assertEquals(6, p.size); assertTrue("run $it", p.none { q -> q.id in used }); assertTrue("run $it", p.groupingBy { q -> q.kind }.eachCount().size >= 2); p.forEach { q -> used[q.id] = now }; now += day }
        val p = pickPrompts(OwnPrompts.all, 6, used, now, r); assertEquals(6, p.toSet().size); assertEquals("four were left", 4, p.count { it.id !in used }); assertEquals(40, pickPrompts(OwnPrompts.all, 99, used, now, r).size)
    }
    @Test fun subtitles() {
        val s = readSrt("\uFEFF1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i>\r\nthere\r\n\r\n2\r\n00:00:03.0 --> 00:00:04.25\r\nBye\r\n3\r\n00:01:00,000 --> 00:01:01,000\r\n{\\an8}Up\r\n\r\nnoise\r\n")
        assertEquals(listOf(Said(1_000, 2_500, "Hello\nthere"), Said(3_000, 4_250, "Bye"), Said(60_000, 61_000, "Up")), s); assertTrue(readSrt("nothing here").isEmpty())
    }

    // ---------- what the phone does around the rules ----------
    @Test fun theFileDecidesWhatATakeIsWorth() {
        fun end(noSpace: Boolean = false, failed: Boolean = false, left: Boolean = false, silent: Boolean = false, picture: Boolean = true, sound: Boolean = true, ms: Long = 20_000) = takeEnd(noSpace, failed, left, silent, picture, sound, ms)
        assertEquals(TakeEnd.GOOD, end()); assertEquals(TakeEnd.INTERRUPTED, end(left = true)); assertEquals(TakeEnd.NO_SPACE, end(noSpace = true))
        // The recorder reports an error, but the file plays: it is kept.
        assertEquals(TakeEnd.INTERRUPTED, end(failed = true)); assertEquals(TakeEnd.BROKEN, end(failed = true, ms = 0))
        assertEquals(TakeEnd.NO_PICTURE, end(picture = false)); assertEquals(TakeEnd.NO_SOUND, end(sound = false)); assertEquals(TakeEnd.NO_SOUND, end(silent = true)); assertEquals(TakeEnd.BROKEN, end(picture = false, sound = false))
    }

    @Test fun aRunGoesOnAtTheFirstOpenQuestion() {
        val f = InterviewFormats.of("int-hirevue")
        assertEquals(0, resumed(f, 3, emptySet()) { 0 }.at); val s = resumed(f, 3, setOf(0, 1)) { if (it == 2) 1 else 2 }; assertEquals(2, s.at); assertEquals(2, s.take); assertEquals(StudioPart.INTRO, s.part)
        assertEquals(1, resumed(f, 3, setOf(0, 2)) { 0 }.at); assertEquals(StudioPart.DONE, resumed(f, 3, setOf(0, 1, 2)) { 1 }.part)
    }

    private fun tone(level: Float) = FloatArray(WINDOW) { level * kotlin.math.sin(it * 0.3f) }

    @Test fun speechByLoudnessAlone() {
        val quiet = LoudnessFinder(); repeat(40) { assertEquals(0f, quiet.push(tone(0.001f))) }; assertEquals(1f, quiet.push(tone(0.1f))); assertEquals(0f, quiet.push(tone(0.001f)))
        val fan = LoudnessFinder(); val heard = List(200) { fan.push(tone(0.02f)) }; assertTrue(heard.drop(100).all { it == 0f }); assertEquals(1f, fan.push(tone(0.2f)))
    }

    @Test fun onlyThePersonInterrupts() {
        fun until(b: BargeIn, db: Float, speech: Boolean = true, most: Int = 100) = (1..most).firstOrNull { b.push(speech, db) }
        // With headphones 300 ms of speech are enough, and a cough is not.
        assertEquals(10, until(BargeIn(loudspeaker = false), -30f)); val cough = BargeIn(loudspeaker = false); repeat(5) { assertFalse(cough.push(true, -20f)) }; repeat(8) { assertFalse(cough.push(false, -60f)) }; repeat(5) { assertFalse(cough.push(true, -20f)) }
        // Through the loudspeaker the own voice is heard all the time.
        assertEquals(null, until(BargeIn(loudspeaker = true), -30f, most = 1_000)); val b = BargeIn(loudspeaker = true); repeat(40) { assertFalse(b.push(true, -30f)) }; assertEquals(10, until(b, -22f))
    }

    @Test fun loudnessCountsOnlyInSpeech() {
        val l = Loudness(); assertEquals(null, l.percent); repeat(50) { l.push(tone(0.001f), false) }; assertEquals(null, l.percent)
        repeat(50) { l.push(tone(0.3f), true) }; assertEquals(100, l.percent); repeat(50) { l.push(tone(0.01f), true) }; assertEquals(50, l.percent)
    }

    @Test fun sentencesKeepTheirTimes() {
        val all = sentences(Said(10_000, 20_000, "Saya memimpin tim kecil. Kami selesai tepat waktu! Hasilnya bagus"))
        assertEquals(listOf("Saya memimpin tim kecil.", "Kami selesai tepat waktu!", "Hasilnya bagus"), all.map { it.text }); assertEquals(10_000, all.first().start); assertEquals(20_000, all.last().end)
        assertTrue(all.zipWithNext().all { (a, b) -> a.end <= b.start && a.start < a.end }); assertEquals(1, sentences(Said(0, 1_000, "Ya")).size)
    }

    @Test fun describedNoisesAreNoWords() { assertEquals("Halo semua", cleanHeard(" [MUSIC] Halo (applause) semua ♪ ")); assertEquals("", cleanHeard("[BLANK_AUDIO]")) }

    @Test fun aFaceOnTheSensorInTheMirror() {
        // The sensor of a front camera lies on its side and is turned by 270 degrees. A face in the middle stays in the middle.
        val m = faceInPicture(0.4f, 0.4f, 0.6f, 0.6f, 270, 4f / 3, 4f / 3); assertEquals(0.5f, m.x, 0.001f); assertEquals(0.5f, m.y, 0.001f)
        // The start of the long side of the sensor is the bottom of the upright picture.
        val low = faceInPicture(0.0f, 0.4f, 0.2f, 0.6f, 270, 4f / 3, 4f / 3); assertTrue("${low.y}", low.y > 0.8f); assertEquals(0.5f, low.x, 0.001f)
        // A narrow picture uses only the middle of the sensor, so the same face is wider in it.
        val cropped = faceInPicture(0.4f, 0.4f, 0.6f, 0.6f, 0, 4f / 3, 1f); assertTrue(cropped.width > 0.25f)
    }
}
