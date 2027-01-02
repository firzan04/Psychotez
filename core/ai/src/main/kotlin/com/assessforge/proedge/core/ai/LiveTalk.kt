package com.assessforge.proedge.core.ai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.assessforge.proedge.core.audio.AudioRoute
import com.assessforge.proedge.core.audio.UnifiedAudioEngine
import com.assessforge.proedge.core.media.Ears
import com.assessforge.proedge.core.media.Microphone
import com.assessforge.proedge.core.media.VoiceLevel
import com.assessforge.proedge.core.media.WavFile
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPlace
import id.psychotez.ai.LiveEvent
import id.psychotez.ai.LivePlan
import id.psychotez.ai.LiveWire
import id.psychotez.content.model.Lang
import id.psychotez.interview.BargeIn
import id.psychotez.interview.SPEECH_RATE
import id.psychotez.interview.WINDOW
import id.psychotez.interview.WINDOW_MS
import id.psychotez.interview.meanDb
import id.psychotez.interview.peakDb
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/** Plays the voice of the interviewer while it arrives. */
interface LiveSpeaker : AutoCloseable {
    /** 24,000 samples a second, 16 bits. Returns at once. */
    fun play(pcm: ByteArray)
    /** The person speaks. What still waits is thrown away. */
    fun clear()
    /** True until the last sound has left the loudspeaker. */
    val playing: Boolean
}

internal class TrackSpeaker(scope: CoroutineScope) : LiveSpeaker {
    private val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(LiveWire.RATE_OUT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
    private val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(format)
        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(LiveWire.RATE_OUT, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), LiveWire.RATE_OUT / 2)).build().apply { play() }
    private val queue = Channel<ByteArray>(Channel.UNLIMITED); private val waiting = AtomicLong(0); @Volatile private var quietAt = 0L
    private val writer = scope.launch(Dispatchers.IO) { for (pcm in queue) { track.write(pcm, 0, pcm.size); if (waiting.addAndGet(-pcm.size.toLong()) <= 0) quietAt = System.nanoTime() + IN_THE_TRACK_NANOS } }
    override fun play(pcm: ByteArray) { waiting.addAndGet(pcm.size.toLong()); queue.trySend(pcm) }
    override fun clear() { while (true) { val pcm = queue.tryReceive().getOrNull() ?: break; waiting.addAndGet(-pcm.size.toLong()) }; track.pause(); track.flush(); track.play(); quietAt = 0 }
    override val playing get() = waiting.get() > 0 || System.nanoTime() < quietAt
    override fun close() { writer.cancel(); track.pause(); track.flush(); track.release() }
    private companion object { /** What the track itself still holds after the last piece was handed over. */ const val IN_THE_TRACK_NANOS = 300_000_000L }
}

enum class LivePart { CONNECTING, ASKING, LISTENING }
/** @property asked what the interviewer says at the moment. @property heard what the server understood of the answer so far */
data class LiveNow(val part: LivePart = LivePart.CONNECTING, val at: Int = 0, val followUp: Int = 0, val asked: String = "", val heard: String = "", val level: VoiceLevel = VoiceLevel(), val leftMs: Long = LiveWire.LONGEST_MS)
/**
 * One answer: where it belongs, what was really asked, and the texts of both sides.
 * @property spoke false when nobody said anything
 * @property whole false when the conversation stopped in the middle of it
 */
class LiveTurn(val at: Int, val followUp: Int, val asked: String, val heard: String, val sound: File, val durationMs: Long, val spoke: Boolean, val whole: Boolean)
/** Where the conversation keeps its answers. */
interface LiveKeeper {
    /** A new file for the sound of one answer. Called before the person can speak. */
    suspend fun open(at: Int, followUp: Int, asked: String): File
    /** Every opened answer comes back here once, also the last one after the line was cut. */
    suspend fun close(turn: LiveTurn)
}
enum class LiveEnd {
    /** All questions were asked, or the eight minutes are over. */
    OVER,
    /** The line is cut, or nothing came back. The interview on the phone goes on from here. */
    LOST,
}

internal sealed interface LiveMail { class Event(val e: LiveEvent) : LiveMail; data object Cut : LiveMail }

/** Opens the line. Everything that arrives lands in the inbox. An address holds the key, so nothing about a request is ever logged. */
internal class LiveClient(private val client: OkHttpClient, val speaker: (CoroutineScope) -> LiveSpeaker) {
    fun open(address: String, inbox: Channel<LiveMail>): WebSocket = client.newWebSocket(Request.Builder().url(address).build(), object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) { for (e in LiveWire.read(text)) inbox.trySend(LiveMail.Event(e)) }
        // Gemini sends its JSON as bytes.
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onMessage(webSocket, bytes.utf8())
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null); inbox.trySend(LiveMail.Cut) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { Log.i("LiveTalk", "the line is cut: ${t::class.simpleName}, ${response?.code}"); inbox.trySend(LiveMail.Cut) }
    })
}

/** An interview that Gemini leads by voice. The app counts the questions, keeps the sound of every answer, and ends it in time. */
class LiveTalk @Inject internal constructor(private val settings: AiSettings, private val list: ModelList, private val keys: KeySafe, private val desk: AiDesk, private val microphone: Microphone, private val ears: Ears, private val audio: UnifiedAudioEngine, private val client: LiveClient) {
    private val mutableNow = MutableStateFlow(LiveNow()); val now: StateFlow<LiveNow> = mutableNow.asStateFlow()

    /** The switch is on, there is a key, and everything that has to be read was read. */
    val ready: Flow<Boolean> = combine(settings.choices, keys.places) { c, k -> c.live && AiPlace.GEMINI in k && c.billingRead && c.geminiPaid && AiPlace.GEMINI in c.privacyRead && list.model(c, AiPlace.GEMINI, live = true) != null }
    suspend fun trouble(): AiFailure? = if (desk.overLimit()) AiFailure.LIMIT_REACHED else null

    /** Leads the whole conversation. */
    suspend fun run(questions: List<String>, lang: Lang, keeper: LiveKeeper): LiveEnd = withContext(Dispatchers.Default) {
        mutableNow.value = LiveNow(); val c = settings.now(); val model = list.model(c, AiPlace.GEMINI, live = true); val info = list.now.value.info(AiPlace.GEMINI); val key = keys.read(AiPlace.GEMINI)
        if (model == null || info == null || key == null) return@withContext LiveEnd.LOST
        val inbox = Channel<LiveMail>(Channel.UNLIMITED); val begun = System.nanoTime(); var secondsOut = 0.0
        val socket = try { client.open(LiveWire.address(info, key), inbox) } catch (_: IllegalArgumentException) { return@withContext LiveEnd.LOST } // its text would hold the address
        try {
            coroutineScope {
                val end = Conversation(this, questions, lang, socket, inbox, keeper) { secondsOut += it }.lead(model.id)
                coroutineContext.cancelChildren(); end
            }
        } finally {
            socket.cancel(); withContext(NonCancellable) { desk.countTalk(model, ((System.nanoTime() - begun) / 1_000_000_000).toInt(), secondsOut.toInt()) }
        }
    }

    private inner class Conversation(private val scope: CoroutineScope, private val questions: List<String>, private val lang: Lang, private val socket: WebSocket, private val inbox: Channel<LiveMail>, private val keeper: LiveKeeper, private val spoke: (Double) -> Unit) {
        private val plan = LivePlan(questions); private val speaker = client.speaker(scope); private val said = StringBuilder(); private val heard = StringBuilder()
        private var place: LivePlan.Place? = null; private var asked = ""
        /** The sound of the answer that is being given. Used by the microphone and by the line, one at a time. */
        private val lock = Any(); private var wav: WavFile? = null; private var wavFile: File? = null; private var voiced = false
        @Volatile private var lastSign = System.nanoTime(); @Volatile private var waitsForServer = false

        suspend fun lead(model: String): LiveEnd {
            socket.send(LiveWire.setup(model, LiveWire.interviewer(questions, lang)).toString())
            if (withTimeoutOrNull(CONNECT_MS) { var open: Boolean? = null; while (open == null) { val m = inbox.receive(); if (m is LiveMail.Cut) open = false else if (m is LiveMail.Event && m.e == LiveEvent.Ready) open = true }; open } != true) { speaker.close(); return LiveEnd.LOST }
            socket.send(LiveWire.words("Begin now with the first question.").toString()); lastSign = System.nanoTime(); waitsForServer = true
            val mike = scope.launch { listen() }; val clock = scope.launch { watch() }
            try { return events() } finally { mike.cancel(); clock.cancel(); speaker.close(); withContext(NonCancellable) { finishAnswer(whole = false) } }
        }

        private suspend fun events(): LiveEnd {
            val from = System.nanoTime()
            while (true) {
                val left = LiveWire.LONGEST_MS - (System.nanoTime() - from) / 1_000_000; val m = (if (left <= 0) null else withTimeoutOrNull(left) { inbox.receive() }) ?: return LiveEnd.OVER
                if (m !is LiveMail.Event) return LiveEnd.LOST
                lastSign = System.nanoTime(); waitsForServer = false
                when (val e = m.e) {
                    is LiveEvent.Sound -> { closeSound(); val pcm = Base64.getDecoder().decode(e.base64); spoke(pcm.size / 2.0 / LiveWire.RATE_OUT); speaker.play(pcm); mutableNow.update { it.copy(part = LivePart.ASKING) } }
                    is LiveEvent.Said -> { said.append(e.text); mutableNow.update { it.copy(asked = said.toString().trim()) } }
                    is LiveEvent.Heard -> { heard.append(e.text); mutableNow.update { it.copy(heard = heard.toString().trim()) } }
                    LiveEvent.Interrupted -> speaker.clear()
                    LiveEvent.TurnOver -> {
                        // What the server understood can arrive late, so the answer before is finished only now.
                        finishAnswer(); if (plan.last) { while (speaker.playing) delay(50); return LiveEnd.OVER }
                        if (said.isBlank()) continue
                        asked = said.toString().trim(); said.clear(); val p = plan.asked(asked); place = p
                        mutableNow.update { it.copy(at = p.at, followUp = p.followUp, asked = asked, heard = "", leftMs = left) }; openSound(p)
                    }
                    LiveEvent.GoingAway -> return LiveEnd.LOST
                    LiveEvent.Ready -> Unit
                }
            }
        }

        private suspend fun openSound(p: LivePlan.Place) { val f = keeper.open(p.at, p.followUp, asked); synchronized(lock) { wavFile = f; wav = WavFile(f); voiced = false } }
        private fun closeSound() = synchronized(lock) { wav?.close(); wav = null }
        private suspend fun finishAnswer(whole: Boolean = true) {
            val (f, spokeAny) = synchronized(lock) { wav?.close(); wav = null; (wavFile to voiced).also { wavFile = null } }; if (f == null) return; val p = place ?: return; val text = heard.toString().trim(); heard.clear()
            keeper.close(LiveTurn(p.at, p.followUp, asked, text, f, WavFile.lengthMs(f), spokeAny || text.isNotEmpty(), whole))
        }

        /** Sends the microphone in pieces of a tenth of a second. While the interviewer speaks through the loudspeaker, silence is sent instead, so that it does not hear itself. */
        private suspend fun listen() {
            val headphones = audio.route.value.let { it == AudioRoute.WIRED || it == AudioRoute.USB || it == AudioRoute.BLUETOOTH }
            ears.finder().use { finder ->
                val silence = FloatArray(WINDOW); val piece = ArrayList<FloatArray>(3); val memory = ArrayDeque<FloatArray>(); var barge: BargeIn? = null; var quietMs = 0
                microphone.listen(loudspeaker = !headphones).collect { window ->
                    val speech = finder.push(window) >= 0.5f; val talking = speaker.playing; mutableNow.update { it.copy(level = VoiceLevel(peakDb(window), speech), part = if (it.part == LivePart.ASKING && !talking) LivePart.LISTENING else it.part) }
                    memory.addLast(window); if (memory.size > BACK) memory.removeFirst(); var send = listOf(window)
                    if (talking && !headphones) {
                        val b = barge ?: BargeIn(loudspeaker = true).also { barge = it }
                        if (b.push(speech, meanDb(window))) { speaker.clear(); barge = null; send = memory.toList() } else send = listOf(silence)
                    } else barge = null
                    if (!talking || send.size > 1) synchronized(lock) { wav?.let { w -> send.forEach(w::write); if (speech) voiced = true } }
                    if (speech && !talking) { quietMs = 0; waitsForServer = false } else { quietMs += WINDOW_MS; if (quietMs in 1_500 until 1_500 + WINDOW_MS && voiced && !talking) { waitsForServer = true; lastSign = System.nanoTime() } }
                    for (w in send) { piece += w; if (piece.size == 3) { socket.send(LiveWire.sound(Base64.getEncoder().encodeToString(pcm(piece))).toString()); piece.clear() } }
                }
            }
        }
        private fun pcm(windows: List<FloatArray>): ByteArray { val b = ByteBuffer.allocate(windows.size * WINDOW * 2).order(ByteOrder.LITTLE_ENDIAN); for (w in windows) for (x in w) b.putShort((x.coerceIn(-1f, 1f) * 32_767).toInt().toShort()); return b.array() }

        /** A server that stays silent although it is its turn counts as lost. Better a question from the phone than waiting for nothing. */
        private suspend fun watch() { while (true) { delay(500); if (waitsForServer && !speaker.playing && System.nanoTime() - lastSign > SILENT_NANOS) { Log.i(TAG, "the server does not answer"); inbox.trySend(LiveMail.Cut) } } }
    }

    private companion object { const val TAG = "LiveTalk"; const val CONNECT_MS = 12_000L; const val SILENT_NANOS = 15_000_000_000L; /** A good second. */ const val BACK = SPEECH_RATE * 11 / 10 / WINDOW }
}
