package com.assessforge.proedge

import android.app.Application
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.core.session.SoloRun
import id.psychotez.etray.Lane
import id.psychotez.etray.Mail
import id.psychotez.games.Arrows
import id.psychotez.games.GameRecord
import id.psychotez.games.StopSigns
import id.psychotez.games.Tickets
import id.psychotez.pack.Both
import id.psychotez.content.model.Lang
import id.psychotez.pack.Pack
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import id.psychotez.tapgrid.TARGETS
import id.psychotez.tapgrid.generateSheet
import id.psychotez.tapgrid.isTarget
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private val json = Json { ignoreUnknownKeys = true }
private fun mail(n: Int, lane: Lane) = Both("Pesan $n", "Message $n").let { Mail(n, 0, lane, "ABC"[n % 3].toString(), "CAB"[n % 3].toString(), it, it, it, mapOf("A" to it, "B" to it, "C" to it), it) }

/** Four sessions of each kind that has a screen of its own, better from one to the next, and never perfect. */
internal suspend fun fourSessions(parts: TestParts) {
    val context = ApplicationProvider.getApplicationContext<Application>(); parts.settings().reminder(null)
    val clock = object : SessionClock { var time = System.currentTimeMillis() - 5 * 86_400_000L; override fun elapsed() = time; override fun wall() = time; override val bootCount = 1 }
    val content = PracticeContent(context); val store = RunStore(parts.progress(), content, parts.feeder(), parts.loader(), clock, CoroutineScope(Dispatchers.Default)) {}; val packs = content.packs
    for (day in 0..3) {
        val luck = Random(day + 1L)
        suspend fun play(pack: Pack, work: suspend (SoloRun) -> Unit) { val solo = store.solo(store.start(pack, RunMode.SIMULATION, 1.0, Lang.EN))!!; work(solo); solo.finish(); clock.time += 60_000 }
        play(packs.first { it.runner == Runner.TAP_GRID }) { solo ->
            var at = 0L
            solo.saveItems(List(8 + day) { i ->
                val sheet = generateSheet(i, 9L + day); val right = sheet.numbers.indices.filter { isTarget(sheet.numbers[it]) }; val taken = right.filter { it < 42 || luck.nextInt(6) < 1 + day } + sheet.numbers.indices.filter { !isTarget(sheet.numbers[it]) }.shuffled(luck).take(luck.nextInt(3))
                val from = at; at += 14_000 + i * 900L - day * 1_000
                solo.item(i, "sheet-${i + 1}", "spd.tap_grid", """{"numbers":${sheet.numbers}}""", """{"selected":${taken.sorted()}}""", from, at, points = (TARGETS - (right - taken.toSet()).size).toDouble(), max = TARGETS.toDouble())
            })
        }
        play(packs.first { it.runner == Runner.NUMBER_SHEET }) { solo ->
            solo.saveItems(List(45) { i ->
                val sums = List(maxOf(6, 16 + day * 2 - i / 6 + luck.nextInt(5))) { val a = luck.nextInt(1, 10); val b = luck.nextInt(1, 10); val good = a + b < 10 || luck.nextInt(8) > 1; "$a$b${(a + b + if (good) 0 else 1) % 10}" }
                solo.item(i, "interval-${i + 1}", "spd.koran", """{"form":"KORAN_60","seconds":30}""", sums.joinToString(""), i * 30_000L, (i + 1) * 30_000L, points = sums.size.toDouble(), max = sums.size.toDouble())
            })
        }
        play(packs.first { it.runner == Runner.GAMES }) { solo ->
            fun row(at: Int, game: String, record: GameRecord) = solo.item(at, game, "game.$game", """{"game":"$game","seed":1,"slow":false}""", json.encodeToString(GameRecord.serializer(), record), at * 100_000L, at * 100_000L + 90_000)
            solo.saveItems(listOf(
                row(0, "stop", GameRecord.Stop(StopSigns.make(4L + day).map { s -> GameRecord.StopRound(s, if (s.go || luck.nextInt(3) == 0) 260L + luck.nextInt(160) - day * 10 else null) })),
                row(1, "arrows", GameRecord.ArrowGame(Arrows.make(5L + day).map { t -> GameRecord.ArrowRound(t, if (t.changed && luck.nextInt(3) == 0) !t.answerLeft else t.answerLeft, if (t.changed) 980L - day * 40 else 560L + luck.nextInt(120)) })),
                row(2, "sharing", GameRecord.Sharing(5, 7)),
            ))
        }
        play(packs.first { it.runner == Runner.ETRAY }) { solo ->
            val mails = List(10) { mail(it + 1, Lane.entries[it * 7 % 4]) }; var at = 20_000L
            solo.saveItems(mails.map { m ->
                solo.log("mail_opened", m.number); clock.time += 25_000L + luck.nextInt(70_000); at += 50_000; val sent = m.number < 9 || day > 2; if (sent) solo.log("mail_sent", m.number); clock.time += 3_000; solo.log("mail_closed", m.number)
                val lane = if (luck.nextInt(5) > day) Lane.OTHER else m.lane; val most = if (luck.nextInt(4) <= day) m.best else "ABC".first { "$it" != m.best && "$it" != m.worst }.toString()
                solo.item(m.number - 1, "mail-${m.number}", "work.etray", json.encodeToString(Mail.serializer(), m), if (sent) """{"lane":"$lane","most":"$most","least":"${m.worst}","arrivedMs":0,"sentMs":$at}""" else """{"arrivedMs":0}""", 0, at, sent, points = 3.0, max = 6.0)
            })
        }
        clock.time += 86_400_000
    }
}

/** What the sessions with a screen of their own say at their end. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class EndPagesTest {
    @get:Rule(order = 0) val first = Prepared { fourSessions(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "e-") { test.methodName } }
    private fun Walker<MainActivity>.open(title: String) { tapButton("Results"); tap("All practice, tests and Checks"); tap(title); waitFor("Once more") }

    @Test fun tapGrid() = walk.through { open("Tap the numbers"); picture("tap"); waitFor("Few mistakes and a steady pace"); picture("tap-tips"); waitFor("Time for each sheet"); picture("tap-time"); waitFor(hasContentDescription("over your last 4 sessions", substring = true)); picture("tap-runs") }
    @Test fun sheet() = walk.through { open("Number sheet"); picture("sheet"); waitFor("Where you can improve"); picture("sheet-tips"); waitFor(hasContentDescription("over your last 4 sessions", substring = true)); picture("sheet-runs") }
    @Test fun games() = walk.through { open("Twelve games"); picture("games"); waitFor("Arrows"); picture("games-arrows") }
    @Test fun etray() = walk.through { open("Emails at work"); picture("etray"); waitFor("Where you can improve"); picture("etray-tips"); waitFor("Time for each email"); picture("etray-time"); waitFor(hasContentDescription("over your last 4 sessions", substring = true)); picture("etray-runs") }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h780dp-night-xhdpi", fontScale = 2f)
class EndPagesLargeTest {
    @get:Rule(order = 0) val first = Prepared { fourSessions(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "el-") { test.methodName } }
    private fun Walker<MainActivity>.open(title: String) { tapButton("Hasil"); tap("Semua latihan"); tap(title); waitFor("Coba lagi") }

    @Test fun tapGrid() = walk.through { open("Ketuk angka"); waitFor("Waktu per lembar"); picture("tap") }
    @Test fun sheet() = walk.through { open("45 kolom"); waitFor("Yang bisa kamu tingkatkan"); picture("sheet") }
    @Test fun etray() = walk.through { open("Surel di kantor"); waitFor("Waktu per email"); picture("etray") }
}
