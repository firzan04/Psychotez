package id.psychotez.interview

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Everything that listens works with 16,000 samples a second, in windows of 512 (32 ms). */
const val SPEECH_RATE = 16_000
const val WINDOW = 512
const val WINDOW_MS = 32

/** Turns "somebody speaks" of each window into turns. A knock is too short to be one, and a pause for thought does not end one. */
class TurnDetector(private val endSilenceMs: Int, private val startProb: Float = 0.55f, private val keepProb: Float = 0.30f, private val minSpeechMs: Int = 250, private val frameMs: Int = WINDOW_MS) {
    sealed interface Event {
        data class Start(val firstFrame: Int) : Event
        data class End(val lastFrame: Int) : Event
    }
    var speaking = false; private set
    private var speechMs = 0; private var silenceMs = 0; private var first = -1; private var last = -1

    fun push(frame: Int, prob: Float): Event? {
        if (!speaking) {
            if (prob >= startProb || (speechMs > 0 && prob >= keepProb)) {
                if (speechMs == 0) first = frame
                speechMs += frameMs
                if (speechMs >= minSpeechMs) { speaking = true; silenceMs = 0; last = frame; return Event.Start(first) }
            } else speechMs = 0
            return null
        }
        if (prob >= keepProb) { silenceMs = 0; last = frame } else silenceMs += frameMs
        if (silenceMs < endSilenceMs) return null
        return end()
    }
    /** The sound is over. Closes a turn that is still open. */
    fun end(): Event? = if (!speaking) null else { speaking = false; speechMs = 0; Event.End(last) }
}

/** A stretch of sound with the place where it began. */
class Piece(val startMs: Long, val samples: FloatArray) { val endMs get() = startMs + samples.size * 1000L / SPEECH_RATE }

/**
 * Cuts sound into turns. A turn begins 500 ms before its first window, so that a soft first consonant is not lost. Because a turn is
 * known only eight windows after it began, the memory must reach back 8,000 + 8 x 512 samples.
 */
class SpeechCutter(endSilenceMs: Int, private val longestMs: Int = 28_000) {
    private val detector = TurnDetector(endSilenceMs); private val memory = FloatArray(MEMORY); private var total = 0L; private var frame = 0; private var free = 0L
    private var open: FloatList? = null; private var openAt = 0L
    val speaking get() = detector.speaking
    /** True for each window in which somebody spoke. Pauses are counted from it. */
    val flags = ArrayList<Boolean>()

    /** Takes one window of [WINDOW] samples. Gives back the turns that ended with it. */
    fun push(window: FloatArray, speech: Float): List<Piece> {
        require(window.size == WINDOW); for (x in window) { memory[(total++ % MEMORY).toInt()] = x }
        flags += speech >= 0.5f; open?.add(window); val done = ArrayList<Piece>()
        when (val e = detector.push(frame++, speech)) {
            is TurnDetector.Event.Start -> { openAt = max(free, e.firstFrame.toLong() * WINDOW - LEAD).coerceAtLeast(max(0, total - MEMORY)); open = FloatList().also { it.add(back(openAt)) } }
            is TurnDetector.Event.End -> close(e.lastFrame)?.let(done::add)
            null -> Unit
        }
        open?.let { o -> if (o.size >= longestMs * (SPEECH_RATE / 1000)) done += split(o) }
        return done
    }
    fun end(): List<Piece> = listOfNotNull((detector.end() as? TurnDetector.Event.End)?.let { close(it.lastFrame) })
    /** What was said so far in the open turn. */
    fun current(): FloatArray = open?.toArray() ?: FloatArray(0)

    private fun back(from: Long) = FloatArray((total - from).toInt()) { memory[((from + it) % MEMORY).toInt()] }
    private fun close(lastFrame: Int): Piece? { val o = open ?: return null; open = null; val end = min(openAt + o.size, (lastFrame + 1L) * WINDOW + TAIL); free = end; val n = (end - openAt).toInt(); return if (n <= 0) null else Piece(openAt * 1000 / SPEECH_RATE, o.take(n)) }
    /** Too long for one go of the recogniser: cuts at the quietest window of the last three seconds. */
    private fun split(o: FloatList): Piece {
        val from = (o.size - 3 * SPEECH_RATE) / WINDOW; val to = o.size / WINDOW; val cut = ((from until to).minBy { w -> o.energy(w * WINDOW, WINDOW) } + 1) * WINDOW
        val piece = Piece(openAt * 1000 / SPEECH_RATE, o.take(cut)); val rest = FloatList().also { it.add(o.drop(cut)) }; openAt += cut; free = openAt; open = rest; return piece
    }

    private class FloatList { private var a = FloatArray(1 shl 16); var size = 0; private set
        fun add(x: FloatArray) { if (size + x.size > a.size) a = a.copyOf(max(a.size * 2, size + x.size)); x.copyInto(a, size); size += x.size }
        fun take(n: Int) = a.copyOfRange(0, n); fun drop(n: Int) = a.copyOfRange(n, size); fun toArray() = take(size)
        fun energy(from: Int, n: Int): Double { var s = 0.0; for (i in from until min(from + n, size)) s += a[i] * a[i]; return s }
    }
    companion object { const val MEMORY = 16_384; const val LEAD = 8_000; private const val TAIL = 3_200 }
}

// ---------- loudness ----------
enum class Volume { QUIET, GOOD, LOUD }
/** Decibels below the loudest value that fits. Silence counts as -90. */
fun peakDb(samples: FloatArray, from: Int = 0, to: Int = samples.size): Float { var m = 0f; for (i in from until to) m = max(m, abs(samples[i])); return decibel(m.toDouble()) }
fun meanDb(samples: FloatArray, from: Int = 0, to: Int = samples.size): Float { if (to <= from) return QUIETEST; var s = 0.0; for (i in from until to) s += samples[i].toDouble() * samples[i]; return decibel(sqrt(s / (to - from))) }
private fun decibel(x: Double) = if (x <= 0) QUIETEST else max(QUIETEST, (20 * log10(x)).toFloat())
private const val QUIETEST = -90f
fun volume(peakDb: Float) = when { peakDb < -24f -> Volume.QUIET; peakDb > -6f -> Volume.LOUD; else -> Volume.GOOD }

/** Tells speech from silence by loudness alone, for a phone without the speech detector. It follows a steady noise within three seconds. */
class LoudnessFinder {
    private val last = ArrayDeque<Float>()
    fun push(window: FloatArray): Float {
        val db = meanDb(window); last.addLast(db); if (last.size > 94) last.removeFirst()
        val floor = if (last.size < 16) -60f else last.sorted()[last.size / 10].coerceAtLeast(-70f)
        return if (db > max(floor + 10, -48f)) 1f else 0f
    }
}

/**
 * Notices that the person starts to speak while the app talks. Through the loudspeaker the microphone also hears the app, so only
 * somebody who is clearly louder than the app was in its first second counts.
 */
class BargeIn(private val loudspeaker: Boolean, private val needMs: Int = 300) {
    private var own = -90f; private var windows = 0; private var speechMs = 0
    fun push(speech: Boolean, db: Float): Boolean {
        val learning = loudspeaker && windows++ < LEARN; if (learning) own = max(own, db)
        speechMs = if (speech && !learning && (!loudspeaker || db > own + LOUDER)) speechMs + WINDOW_MS else max(0, speechMs - WINDOW_MS)
        return speechMs >= needMs
    }
    private companion object { const val LEARN = 1_000 / WINDOW_MS; const val LOUDER = 4f }
}

/** Share of the speech that was neither too quiet nor too loud, in percent. Looks at five windows at a time, because a single one may fall between two syllables. */
class Loudness {
    private var peak = -90f; private var spoken = 0; private var n = 0; private var all = 0; private var good = 0
    fun push(window: FloatArray, speech: Boolean) { peak = max(peak, peakDb(window)); if (speech) spoken++; if (++n == 5) { if (spoken >= 3) { all++; if (volume(peak) == Volume.GOOD) good++ }; peak = -90f; spoken = 0; n = 0 } }
    val percent: Int? get() = if (all == 0) null else (good * 100 + all / 2) / all
}

// ---------- another sample rate ----------
/** Brings sound of any rate to [to] samples a second. Tones that the new rate cannot hold are taken out first, or they would come back as noise. */
class Resampler(private val from: Int, private val to: Int = SPEECH_RATE) {
    private val step = from.toDouble() / to; private val cut = min(1.0, to.toDouble() / from) * 0.94; private val half = ceil(HALF / cut).toInt()
    private var held = FloatArray(half); private var at = half.toDouble()
    fun push(x: FloatArray): FloatArray {
        if (from == to) return x
        val all = held + x; val n = max(0, ceil((all.size - half - at) / step).toInt()); val out = FloatArray(n)
        for (i in 0 until n) { val p = at + i * step; val first = ceil(p - half).toInt().coerceAtLeast(0); val end = min(all.size - 1, (p + half).toInt()); var s = 0.0; for (k in first..end) s += all[k] * weight(k - p); out[i] = s.toFloat() }
        at += n * step; val drop = (at - half).toInt().coerceIn(0, all.size); held = all.copyOfRange(drop, all.size); at -= drop; return out
    }
    fun end(): FloatArray = if (from == to) FloatArray(0) else push(FloatArray(half))
    private fun weight(d: Double): Double { if (abs(d) >= half) return 0.0; val t = PI * d * cut; val sinc = if (abs(t) < 1e-9) 1.0 else sin(t) / t; val w = sin(PI * (d / half + 1) / 2); return cut * sinc * w * w }
    private companion object { const val HALF = 16 }
}
