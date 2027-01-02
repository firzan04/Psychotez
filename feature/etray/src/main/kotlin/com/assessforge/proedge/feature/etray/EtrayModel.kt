package com.assessforge.proedge.feature.etray

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.session.LiveRun
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.RunTimer
import com.assessforge.proedge.core.session.SoloResult
import com.assessforge.proedge.core.session.SoloRun
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import id.psychotez.content.model.Lang
import id.psychotez.etray.Inbox
import id.psychotez.etray.InboxScore
import id.psychotez.etray.Lane
import id.psychotez.etray.Mail
import id.psychotez.etray.MailEvent
import id.psychotez.etray.Scenario
import id.psychotez.etray.openTimes
import id.psychotez.etray.score
import id.psychotez.pack.RunMode
import id.psychotez.progress.EndState
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class EtrayTab { INBOX, DIARY, BRIEFING }

@Serializable
data class EtrayState(val inbox: Inbox = Inbox(), val open: Int? = null, val tab: EtrayTab = EtrayTab.INBOX, val timer: RunTimer, val paused: Boolean = false)
/** How one email was left, saved together with the email itself. */
@Serializable data class MailDone(val lane: Lane? = null, val most: String? = null, val least: String? = null, val arrivedMs: Long? = null, val sentMs: Long? = null)

internal val EtrayJson = Json { ignoreUnknownKeys = true }
internal fun scenario(context: Context): Scenario = context.assets.open("practice/inbox.json").use { EtrayJson.decodeFromString(Scenario.serializer(), it.reader().readText()) }

@HiltViewModel
class EtrayModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore, @ApplicationContext private val context: Context) : ViewModel() {
    val runId: String = checkNotNull(saved["run"])
    data class Shown(val scenario: Scenario? = null, val now: EtrayState? = null, val lang: Lang = Lang.EN, val training: Boolean = false, val banner: Int? = null, val over: Boolean = false, val saved: Boolean = false)
    private val mutableState = MutableStateFlow(Shown()); val state: StateFlow<Shown> = mutableState.asStateFlow()
    private var run: SoloRun? = null; private var mails = emptyList<Mail>()
    /** While a finger is on the screen no row may appear, because it would move the others away from under it. */
    @Volatile var touching = false
    private var openedAt = 0L

    init { viewModelScope.launch {
        val solo = store.solo(runId); if (solo == null) { mutableState.value = Shown(over = true, saved = true); return@launch }
        val scenario = withContext(Dispatchers.IO) { scenario(context) }; run = solo; mails = scenario.mails
        val state = solo.saved?.let { EtrayJson.decodeFromString(EtrayState.serializer(), it) } ?: EtrayState(timer = RunTimer(solo.pack.seconds?.let { solo.scaled(it * 1000L) })).let { it.copy(inbox = it.inbox.arrivals(mails, 0, solo.factor)) }
        mutableState.value = Shown(scenario, state, solo.lang, solo.mode == RunMode.TRAINING); save()
        while (!mutableState.value.over) { step(solo); delay(200) }
    } }

    private suspend fun step(solo: SoloRun) {
        val s = mutableState.value.now ?: return; if (s.paused) return; val now = s.timer.active(solo.now)
        if ((s.timer.remaining(solo.now) ?: 1) <= 0) { solo.log("time_up"); finish(solo, EndState.FINISHED); return }
        if (touching) return
        val next = s.inbox.arrivals(mails, now, solo.factor); val new = next.arrived.keys - s.inbox.arrived.keys; if (new.isEmpty()) return
        for (n in new) solo.log("mail_arrived", n, """{"plannedSec":${mails.first { it.number == n }.arriveSec},"actualMs":$now}""")
        mutableState.value = mutableState.value.copy(now = s.copy(inbox = next), banner = new.last()); save()
        viewModelScope.launch { delay(BANNER_MS); if (mutableState.value.banner == new.last()) mutableState.value = mutableState.value.copy(banner = null) }
    }

    private fun save() { val s = mutableState.value.now ?: return; run?.save { EtrayJson.encodeToString(EtrayState.serializer(), s) } }
    private fun change(f: (EtrayState, Long) -> EtrayState) { val solo = run ?: return; val s = mutableState.value.now ?: return; if (mutableState.value.over || s.paused) return; mutableState.value = mutableState.value.copy(now = f(s, s.timer.active(solo.now))); save() }

    fun remaining(): Long? = run?.let { mutableState.value.now?.timer?.remaining(it.now) }
    fun tab(tab: EtrayTab) { run?.log("tab_opened", data = """{"tab":"${tab.name}"}"""); change { s, _ -> s.copy(tab = tab) } }
    fun open(mail: Int) { openedAt = run?.now ?: 0; run?.log("mail_opened", mail); change { s, _ -> s.copy(open = mail, inbox = s.inbox.opened(mail)) } }
    fun close() { mutableState.value.now?.open?.let { run?.log("mail_closed", it, """{"openMs":${(run?.now ?: 0) - openedAt}}""") }; change { s, _ -> s.copy(open = null) } }
    /** @param how drag, sheet, chip or reader */
    fun lane(mail: Int, lane: Lane?, how: String) = change { s, _ -> run?.log("lane_set", mail, """{"from":${s.inbox.lanes[mail]?.let { "\"$it\"" }},"to":${lane?.let { "\"$it\"" }},"method":"$how"}"""); s.copy(inbox = s.inbox.lane(mail, lane)) }
    fun most(mail: Int, letter: String) = change { s, _ -> s.copy(inbox = s.inbox.most(mail, letter)).also { run?.log("response_marked", mail, """{"kind":"most","letter":"${it.inbox.most[mail] ?: "none"}"}""") } }
    fun least(mail: Int, letter: String) = change { s, _ -> s.copy(inbox = s.inbox.least(mail, letter)).also { run?.log("response_marked", mail, """{"kind":"least","letter":"${it.inbox.least[mail] ?: "none"}"}""") } }
    fun send(mail: Int) {
        val solo = run ?: return; if (mutableState.value.now?.inbox?.ready(mail) != true) return
        // While training, the sent email stays open and shows what was best. In the simulation the inbox comes back.
        change { s, now -> s.copy(inbox = s.inbox.send(mail, now), open = if (solo.mode == RunMode.TRAINING) mail else null) }
        val box = mutableState.value.now?.inbox ?: return; solo.log("mail_sent", mail, """{"lane":"${box.lanes[mail]}","most":"${box.most[mail]}","least":"${box.least[mail]}"}""")
        viewModelScope.launch { solo.saveItems(listOf(row(solo, mails.first { it.number == mail }, box))); if (box.sent.size == mails.size && solo.mode != RunMode.TRAINING) finish(solo, EndState.FINISHED) }
    }
    val allSent get() = mutableState.value.now?.inbox?.sent?.size == mails.size
    fun finish() { val solo = run ?: return; viewModelScope.launch { finish(solo, EndState.FINISHED) } }
    fun end() { val solo = run ?: return; viewModelScope.launch { finish(solo, EndState.INTERRUPTED) } }
    private suspend fun finish(solo: SoloRun, how: EndState) { if (mutableState.value.over) return; val box = mutableState.value.now?.inbox ?: return; mutableState.value = mutableState.value.copy(over = true); solo.saveItems(mails.map { row(solo, it, box) }); solo.finish(how); mutableState.value = mutableState.value.copy(saved = true) }

    fun pause() { val solo = run ?: return; if (solo.mode == RunMode.TRAINING) change { s, _ -> solo.log("session_paused"); s.copy(paused = true, timer = s.timer.stop(solo.now)) } }
    fun resume() { val solo = run ?: return; val s = mutableState.value.now ?: return; solo.log("session_resumed"); mutableState.value = mutableState.value.copy(now = s.copy(paused = false, timer = s.timer.go(solo.now))); save() }
    fun left() { run?.log(LiveRun.AWAY); pause(); save() }
    fun back() { run?.log(LiveRun.BACK) }

    private fun row(solo: SoloRun, m: Mail, box: Inbox) = solo.item(m.number - 1, "mail-${m.number}", SKILL, EtrayJson.encodeToString(Mail.serializer(), m), EtrayJson.encodeToString(MailDone.serializer(), MailDone(box.lanes[m.number], box.most[m.number], box.least[m.number], box.arrived[m.number], box.sent[m.number])), box.arrived[m.number] ?: -1, box.sent[m.number] ?: box.arrived[m.number] ?: -1, m.number in box.sent, points = m.score(box).total.toDouble(), max = 6.0)

    private companion object { const val BANNER_MS = 4_000L; const val SKILL = "wrk.etray" }
}

/** Read back from the saved emails, so a better key would also correct old results. */
class EtrayResult(val run: SoloResult) {
    val mails = run.items.map { EtrayJson.decodeFromString(Mail.serializer(), it.contentJson) }
    val inbox = run.items.map { it.position + 1 to EtrayJson.decodeFromString(MailDone.serializer(), it.answerJson ?: "{}") }.let { all ->
        fun <T : Any> pick(f: (MailDone) -> T?) = all.mapNotNull { (n, d) -> f(d)?.let { n to it } }.toMap()
        Inbox(pick { it.arrivedMs }, emptySet(), pick { it.lane }, pick { it.most }, pick { it.least }, pick { it.sentMs })
    }
    val score: InboxScore = score(mails, inbox)
    /** Milliseconds that each email stood open before it was sent. */
    val times: Map<Int, Long> = openTimes(run.events.map { MailEvent(it.atMs, it.name, it.position) })
}

@HiltViewModel
class EtrayResultModel @Inject constructor(saved: SavedStateHandle, private val store: RunStore) : ViewModel() {
    private val runId: String = checkNotNull(saved["run"]); private val mutableResult = MutableStateFlow<EtrayResult?>(null); val result = mutableResult.asStateFlow()
    /** This run and finished ones with the same time before it, the oldest first. */
    private val mutableRuns = MutableStateFlow<List<EtrayResult>>(emptyList()); val runs = mutableRuns.asStateFlow()
    init { viewModelScope.launch(Dispatchers.Default) { val r = store.soloResult(runId)?.let(::EtrayResult) ?: return@launch; mutableResult.value = r; mutableRuns.value = store.soloBefore(r.run, 11).map(::EtrayResult).reversed() + r } }
    fun note(text: String) { viewModelScope.launch { store.saveNote(runId, text) } }
}
