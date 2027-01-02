package com.assessforge.proedge.core.ai

import android.util.Log
import com.assessforge.proedge.core.assets.ReadyPack
import com.assessforge.proedge.core.database.AiDao
import com.assessforge.proedge.core.database.AiResultRow
import com.assessforge.proedge.core.database.AiUsageRow
import id.psychotez.ai.AiAnswers
import id.psychotez.ai.AiAsk
import id.psychotez.ai.AiChecks
import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiModel
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiPrompt
import id.psychotez.ai.AiResult
import id.psychotez.ai.AiTask
import id.psychotez.ai.HomeAddress
import id.psychotez.ai.Progress
import id.psychotez.ai.Prompts
import id.psychotez.ai.RaterCheck
import id.psychotez.ai.RaterPair
import id.psychotez.ai.Stop
import id.psychotez.ai.Trials
import id.psychotez.ai.Usage
import id.psychotez.ai.Verdict
import id.psychotez.ai.WrittenSoFar
import id.psychotez.ai.bookOf
import id.psychotez.content.model.Lang
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A text with the place and the model that wrote it. Both stand beside it on the screen. */
data class AiAnswer(val id: String, val result: AiResult, val place: AiPlace, val model: String, val createdAt: Long)

sealed interface AiEvent {
    /** @property seconds about how long it takes, when that was measured */
    data class Working(val place: AiPlace, val model: String, val seconds: Int?, val soFar: WrittenSoFar? = null) : AiEvent
    data class Done(val answer: AiAnswer) : AiEvent
    /** @property phoneCan the phone could do it, when the user wants that */
    data class Failed(val why: AiFailure, val place: AiPlace?, val phoneCan: Boolean = false) : AiEvent
}

sealed interface Readiness {
    data class Ready(val place: AiPlace, val model: String, val seconds: Int?) : Readiness
    data class Missing(val why: AiFailure, val place: AiPlace) : Readiness
    /** The user has not given this task a place, so there is no button for it. */
    data object Off : Readiness
}

/**
 * The one way to a model. It knows which place the user chose, keeps the texts that were already written, checks every
 * new one, and adds up what the cloud costs. Nothing it returns ever reaches a grade, an ability or the streak.
 *
 * A request never moves from the phone to another computer. Only the other way round, when the line is cut.
 */
@Singleton
class AiDesk @Inject internal constructor(private val settings: AiSettings, private val list: ModelList, private val keys: KeySafe, private val dao: AiDao, private val phone: PhoneModel, private val lines: AiLines) {
    val choices: Flow<AiChoices> = settings.choices

    // ---------- what is possible now ----------
    /** Changes whenever a model is installed, a key is saved, or a choice is made. */
    fun readiness(task: AiTask): Flow<Readiness> = combine(settings.choices, phone.installed, keys.places, list.now) { c, _, _, _ -> ready(task, c, c.place(task)) }.distinctUntilChanged()
    suspend fun ready(task: AiTask): Readiness = settings.now().let { ready(task, it, it.place(task)) }
    fun readiness(ask: AiAsk): Flow<Readiness> = combine(settings.choices, phone.installed, keys.places, list.now) { c, _, _, _ -> ready(ask.task, c, c.place(ask)) }.distinctUntilChanged()
    /** A question that must not be passed on is always for the phone, and some work has no model there. */
    private fun AiChoices.place(ask: AiAsk): AiPlace? = if (ask.stays) AiPlace.PHONE.takeIf { ask.task.onPhone } else place(ask.task)

    private suspend fun ready(task: AiTask, c: AiChoices, place: AiPlace?): Readiness {
        if (place == null || place !in task.places) return Readiness.Off; fun missing(why: AiFailure) = Readiness.Missing(why, place)
        return when (place) {
            AiPlace.PHONE -> { val pack = phone.chosen(c) ?: return missing(AiFailure.NO_MODEL); if (task.needsRaterCheck && c.raters[raterId(place, pack.pack.id)]?.passed != true) missing(AiFailure.NOT_CHECKED) else Readiness.Ready(place, pack.pack.name, seconds(task, c.phone[pack.pack.id])) }
            AiPlace.HOME -> { if (c.home?.let(HomeAddress::read) == null || c.homeModel == null) return missing(AiFailure.NO_HOME); if (task.needsRaterCheck && c.raters[raterId(place, c.homeModel)]?.passed != true) missing(AiFailure.NOT_CHECKED) else Readiness.Ready(place, c.homeModel, null) }
            AiPlace.CLAUDE, AiPlace.GEMINI -> when {
                !keys.has(place) -> missing(AiFailure.NO_KEY); !c.billingRead || place !in c.privacyRead || place == AiPlace.GEMINI && task.personal && !c.geminiPaid -> missing(AiFailure.NOT_ACCEPTED)
                else -> list.model(c, place)?.let { Readiness.Ready(place, it.name, null) } ?: missing(AiFailure.MODEL_UNKNOWN)
            }
        }
    }
    /** From the speed that was measured here. The instruction and the question are read first, and then the answer is written. */
    private fun seconds(task: AiTask, f: PhoneFacts?): Int? { if (f == null || f.readPerSecond <= 0 || f.writePerSecond <= 0) return null
        val (read, write) = when (task) { AiTask.EXPLAIN -> 460 to 110; AiTask.SIMPLIFY -> 240 to 60; AiTask.FOLLOW_UP -> 330 to 25; AiTask.RATE_ANSWER -> 480 to 45; AiTask.RATE_ESSAY -> 450 to 27; else -> return null }
        return ((if (phone.inMemory) 0.0 else f.loadMs / 1000.0) + read / f.readPerSecond + write / f.writePerSecond).toInt().coerceAtLeast(1)
    }

    // ---------- asking ----------
    /** The newest text about this question or recording that the user has not marked as wrong. */
    suspend fun saved(ask: AiAsk): AiAnswer? {
        val c = settings.now(); val place = c.place(ask) ?: return null; val model = modelId(place, c) ?: return null
        return dao.find(ask.id(place, model))?.takeIf { !it.hidden }?.answer()
    }
    private suspend fun modelId(place: AiPlace, c: AiChoices): String? = when (place) { AiPlace.PHONE -> phone.chosen(c)?.pack?.id; AiPlace.HOME -> c.homeModel; else -> list.model(c, place)?.id }
    private fun AiResultRow.answer(): AiAnswer? = try { AiAnswer(resultId, format.decodeFromString(AiResult.serializer(), json), AiPlace.valueOf(provider), name(AiPlace.valueOf(provider), modelId), createdAt) } catch (_: SerializationException) { null } catch (_: IllegalArgumentException) { null }
    private fun name(place: AiPlace, id: String) = if (place.cloud) list.now.value.find(id)?.name ?: id else if (place == AiPlace.PHONE) phone.nameOf(id) else id

    /**
     * Asks the model of the chosen place. The flow ends with Done or Failed, and ends the work when nobody collects it.
     * @param at another place than the chosen one. Only the phone can be named here, after something else failed
     */
    fun ask(ask: AiAsk, at: AiPlace? = null): Flow<AiEvent> = channelFlow {
        val c = settings.now(); val place = at?.takeIf { it == AiPlace.PHONE } ?: c.place(ask)
        val first = run(ask, c, place) { send(it) }
        // Without a line, the phone helps out. Everything else is for the user to decide.
        val last = if (first is AiEvent.Failed && first.why == AiFailure.OFFLINE && place?.cloud == true && first.phoneCan) run(ask, c, AiPlace.PHONE) { send(it) } else first
        send(last)
    }

    private suspend fun run(ask: AiAsk, c: AiChoices, place: AiPlace?, tell: suspend (AiEvent) -> Unit): AiEvent {
        suspend fun failed(why: AiFailure) = AiEvent.Failed(why, place, phoneCan = place != AiPlace.PHONE && ask.task.onPhone && ready(ask.task, c, AiPlace.PHONE) is Readiness.Ready)
        // The rater check asks for ratings before they are allowed.
        val checking = ask.refId == RaterPair.REF
        when (val r = ready(ask.task, c, place)) { Readiness.Off -> return AiEvent.Failed(AiFailure.NO_MODEL, null); is Readiness.Missing -> if (!(checking && r.why == AiFailure.NOT_CHECKED)) return failed(r.why); is Readiness.Ready -> Unit }
        checkNotNull(place); check(place == AiPlace.PHONE || !ask.stays); val modelId = modelId(place, c) ?: return failed(AiFailure.NO_MODEL); val id = ask.id(place, modelId); val before = dao.find(id)
        if (before != null && !before.hidden) before.answer()?.let { return AiEvent.Done(it) }
        if (place.cloud && dao.spent(month()) >= c.monthlyUsd) return failed(AiFailure.LIMIT_REACHED)
        val prompt = ask.prompt(small = place == AiPlace.PHONE); val seconds = (ready(ask.task, c, place) as? Readiness.Ready)?.seconds; val name = name(place, modelId)
        tell(AiEvent.Working(place, name, seconds)); var room = lines.room(place); var why = AiFailure.BROKEN
        for (attempt in 0 until ATTEMPTS) {
            // After a text that the user called wrong, another beginning leads to another text.
            val seed = attempt + if (before != null) (lines.now() % 100_000).toInt() else 0
            val heard = when (place) {
                AiPlace.PHONE -> onPhone(ask, c, prompt, seed) { tell(AiEvent.Working(place, name, seconds, it)) }
                AiPlace.HOME -> lines.home.ask(prompt, HomeAddress.read(c.home!!)!!, modelId, room)
                else -> list.model(c, place)!!.let { m -> lines.cloud(place).ask(prompt, m, room).also { if (it is Heard.Answer) count(m, it.reply.usage) } }
            }
            val reply = when (heard) { is Heard.Failed -> return failed(heard.why); is Heard.Answer -> heard.reply }
            when (reply.stop) {
                Stop.REFUSED -> return failed(AiFailure.REFUSED)
                Stop.TOO_LONG -> { if (place == AiPlace.PHONE) return failed(AiFailure.TOO_LONG); why = AiFailure.TOO_LONG; room *= 2 }
                Stop.BROKEN -> why = AiFailure.BROKEN
                Stop.DONE -> {
                    val result = ask.read(reply.text, small = place == AiPlace.PHONE); if (result == null) { why = AiFailure.BROKEN; continue }
                    when (val v = ask.check(result)) {
                        is Verdict.Good -> return AiEvent.Done(keep(ask, place, modelId, id, v, name))
                        is Verdict.Again -> { Log.i(TAG, "${ask.task} from $place again: ${v.reason}"); why = if (v.reason == AiChecks.SAME) AiFailure.NOTHING_EASIER else AiFailure.FAILED_CHECKS }
                        // It argued for another answer. A second try would only hide the doubt.
                        Verdict.Hidden -> return failed(AiFailure.FAILED_CHECKS)
                    }
                }
            }
        }
        return failed(why)
    }

    private suspend fun onPhone(ask: AiAsk, c: AiChoices, prompt: AiPrompt, seed: Int, tell: suspend (WrittenSoFar) -> Unit): Heard {
        val pack = phone.chosen(c) ?: return Heard.Failed(AiFailure.NO_MODEL); return onPhone(pack, prompt, seed, tell)
    }
    private suspend fun onPhone(pack: ReadyPack, prompt: AiPrompt, seed: Int, tell: suspend (WrittenSoFar) -> Unit): Heard {
        val parts = MutableStateFlow<WrittenSoFar?>(null)
        val written = coroutineScope {
            val teller = launch { parts.filterNotNull().collect { tell(it) } }
            try { phone.write(pack, prompt, seed) { parts.value = Progress.of(prompt.task, it, if (prompt.task == AiTask.RATE_ESSAY) Prompts.WRITTEN.size else Prompts.STORY.size) } } finally { teller.cancel() }
        }
        written.facts?.let { f -> settings.change { c -> c.copy(phone = c.phone + (pack.pack.id to f.copy(loadMs = if (f.loadMs > 0) f.loadMs else c.phone[pack.pack.id]?.loadMs ?: 0, good = c.phone[pack.pack.id]?.good))) } }
        return written.heard
    }

    private suspend fun keep(ask: AiAsk, place: AiPlace, modelId: String, id: String, good: Verdict.Good, name: String): AiAnswer {
        val now = lines.now(); dao.save(AiResultRow(id, ask.task.name, ask.refId, place.name, modelId, Prompts.VERSION, ask.lang.name, format.encodeToString(AiResult.serializer(), good.result), if (good.changed) "{\"changed\":true}" else "{}", now))
        return AiAnswer(id, good.result, place, name, now)
    }

    // ---------- the texts that were written ----------
    /** Takes a text away and lets the model try again. */
    suspend fun markWrong(id: String) = dao.hide(id)
    suspend fun drop(refId: String) = dao.dropRef(refId)
    /** Texts about a book go when the book went. @param gone tells it for the ids of questions */
    suspend fun tidy(gone: suspend (String) -> Boolean) { for (ref in dao.refs()) bookOf(ref)?.let { if (gone(it)) dao.dropRef(ref) } }
    val kept: Flow<Int> = dao.count()
    suspend fun dropAll() = dao.dropAll()

    // ---------- money ----------
    private fun month() = YearMonth.from(Instant.ofEpochMilli(lines.now()).atZone(ZoneId.systemDefault())).toString()
    fun spending(): Flow<List<AiUsageRow>> = dao.usage(month())
    private suspend fun count(m: AiModel, u: Usage) = dao.add(month(), m.id, u.tokensIn.toLong(), u.tokensOut.toLong(), m.cost(u))
    suspend fun countTalk(m: AiModel, secondsIn: Int, secondsOut: Int) = dao.add(month(), m.id, 0, 0, m.cost(secondsIn, secondsOut))
    suspend fun overLimit() = dao.spent(month()) >= settings.now().monthlyUsd

    // ---------- the other end of a line ----------
    /** The models that the provider knows. It costs nothing, so it also tries a new key. */
    suspend fun names(place: AiPlace): Result<List<String>> = lines.cloud(place).models()
    suspend fun homeNames(address: String): Result<List<String>> = HomeAddress.read(address)?.let { lines.home.models(it) } ?: Result.failure(AiTrouble(AiFailure.NO_HOME))
    /** Lets the computer at home write a few words. @return how many seconds that took */
    suspend fun tryHome(address: String, model: String, lang: Lang): Result<Double> {
        val a = HomeAddress.read(address) ?: return Result.failure(AiTrouble(AiFailure.NO_HOME)); val e = Trials.of(lang).first(); val from = System.nanoTime()
        return when (val h = lines.home.ask(AiAsk.Simplify("trial", e, lang).prompt(small = false), a, model, lines.room(AiPlace.HOME))) { is Heard.Failed -> Result.failure(AiTrouble(h.why)); is Heard.Answer -> if (AiAnswers.read(AiTask.SIMPLIFY, h.reply.text) == null) Result.failure(AiTrouble(AiFailure.BROKEN)) else Result.success((System.nanoTime() - from) / 1e9) }
    }

    // ---------- trying a model out ----------
    /** Two explanations of invented questions. They show how fast the phone is, and whether a file of the user's own can be used at all. */
    suspend fun tryOut(pack: ReadyPack, lang: Lang, tell: suspend (Int) -> Unit = {}): PhoneFacts? {
        var good = 0
        for ((i, e) in Trials.of(lang).withIndex()) {
            tell(i); val ask = AiAsk.Explain("trial", e, lang); val heard = onPhone(pack, ask.prompt(small = true), i) {}
            val reply = (heard as? Heard.Answer)?.reply ?: if (heard is Heard.Failed && heard.why == AiFailure.BUSY) return null else continue
            if (reply.stop == Stop.DONE) ask.read(reply.text, small = true)?.let { if (ask.check(it) is Verdict.Good) good++ }
        }
        settings.change { c -> c.copy(phone = c.phone + (pack.pack.id to (c.phone[pack.pack.id] ?: PhoneFacts()).copy(good = good))) }; return settings.now().phone[pack.pack.id]
    }

    /** The five pairs, one answer after the other. What was rated before the app was closed is not rated again. @return null when it was not finished */
    suspend fun checkRater(place: AiPlace, tell: suspend (done: Int, of: Int) -> Unit): RaterFacts? {
        val c = settings.now(); val model = modelId(place, c) ?: return null; val pairs = RaterCheck.pairs; var sorted = 0; val all = c.copy(places = c.places + (AiTask.RATE_ANSWER to place))
        for ((i, p) in pairs.withIndex()) {
            val two = listOf(false, true).mapIndexed { j, strong ->
                tell(i * 2 + j, pairs.size * 2)
                when (val e = run(p.ask(strong), all, place) {}) { is AiEvent.Done -> e.answer.result as? AiResult.Rating; is AiEvent.Failed -> if (e.why == AiFailure.BROKEN || e.why == AiFailure.FAILED_CHECKS || e.why == AiFailure.TOO_LONG) null else return null; else -> null }
            }
            if (two[0] != null && two[1] != null && RaterCheck.sorts(two[0]!!, two[1]!!)) sorted++
        }
        val facts = RaterFacts(sorted, pairs.size, lines.now()); settings.change { it.copy(raters = it.raters + (raterId(place, model) to facts)) }; dao.dropRef(RaterPair.REF); return facts
    }

    companion object {
        private const val TAG = "AiDesk"; private const val ATTEMPTS = 2
        private val format = Json { ignoreUnknownKeys = true }
        fun raterId(place: AiPlace, model: String) = "$place:$model"
    }
}
