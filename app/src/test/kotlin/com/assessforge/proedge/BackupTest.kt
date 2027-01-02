package com.assessforge.proedge

import android.app.Application
import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.backup.BackupStore
import com.assessforge.proedge.core.backup.Restored
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.session.Feeder
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.QuestionLoader
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import dagger.hilt.android.EntryPointAccessors
import id.psychotez.access.Access
import id.psychotez.backup.BACKUP_TABLES
import id.psychotez.backup.BackupRefusal
import id.psychotez.backup.Manifest
import id.psychotez.backup.Merged
import id.psychotez.backup.NOT_IN_BACKUP
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.Band
import id.psychotez.engine.Bar
import id.psychotez.engine.Positions
import id.psychotez.engine.Target
import id.psychotez.engine.Tier
import id.psychotez.interview.TakeEnd
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Pack
import id.psychotez.pack.PackSection
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.RunMode
import id.psychotez.pack.Source
import id.psychotez.progress.EndState
import id.psychotez.progress.ExamPartRow
import id.psychotez.progress.ExamPlanRow
import id.psychotez.progress.FormatRow
import id.psychotez.progress.InterviewFormatRow
import id.psychotez.progress.InterviewMode
import id.psychotez.progress.InterviewRatingRow
import id.psychotez.progress.InterviewRunRow
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.InterviewWordRow
import id.psychotez.progress.MistakeRow
import id.psychotez.progress.NoteRow
import id.psychotez.progress.OwnPackRow
import id.psychotez.progress.PersonalityRow
import id.psychotez.progress.PracticeFormat
import id.psychotez.progress.ProgressDatabase
import id.psychotez.progress.RatingSource
import id.psychotez.progress.RealResultRow
import id.psychotez.review.TagSource
import id.psychotez.progress.TranscriptState
import id.psychotez.review.Mistake
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One file takes the whole history to another phone, twice does no harm, and a broken file does nothing at all. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val parts = EntryPointAccessors.fromApplication(context, TestParts::class.java)

    private class HandClock(start: String) : SessionClock { var time = Instant.parse(start).toEpochMilli(); private val from = time; override fun elapsed() = time - from + 50_000; override fun wall() = time; override val bootCount = 3 }

    /** A phone of its own, with its own files and its own clock. */
    private inner class Phone(name: String, start: String = "2027-01-04T02:00:00Z") {
        val clock = HandClock(start)
        val folder = File(context.filesDir, "phone-$name-${UUID.randomUUID()}").apply { mkdirs() }
        val progress = Room.databaseBuilder<ProgressDatabase>(context, File(folder, "progress.db").path).setDriver(BundledSQLiteDriver()).build(); val content = Room.databaseBuilder<ContentDatabase>(context, File(folder, "content.db").path).setDriver(BundledSQLiteDriver()).build()
        val settings = AppSettings(File(folder, "settings.preferences_pb")); val practice = PracticeContent(context); private val feeder = Feeder(content, practice, progress.progress()); private val loader = QuestionLoader(QuestionStore(content), content)
        var engine = opened(); val review = ReviewStore(content, progress.decisions()) { clock.time }; val sheets = SheetImporter(content, parts.catalogue(), progress.decisions()) { clock.time }
        val backups get() = BackupStore(progress, engine, review, sheets, clock, File(folder, "backup"), "1.0.0"); private val luck = Random(name.hashCode())
        private fun opened() = EngineStore(progress, content, feeder, loader, clock, settings, CoroutineScope(Dispatchers.Default))
        fun reopen() { engine = opened() }
        suspend fun questions() = Invented.install(parts, into = content)

        suspend fun day(tier: Tier = Tier.LIGHT, most: Int = 200) {
            engine.chooseTier(tier); var n = 0
            while (n++ < most) when (val w = engine.next(Lang.EN) ?: break) {
                is Work.Ask -> { clock.time += 25_000; val right = luck.nextDouble() < 0.8; val k = w.question.key as AnswerKey.Choice; engine.answer(w, Answer.Choice(if (right) k.ids else listOf("ABCDE".map { "$it" }.first { it !in k.ids })), 25_000, guessed = false, aided = false, broken = false, lang = Lang.EN, id = UUID.randomUUID().toString()) }
                is Work.Example -> { clock.time += 30_000; engine.exampleRead(w.slot.id, 30_000) }
                is Work.Drill -> { clock.time += 60_000; engine.drillDone(w.slot.id, w.slot.ref, 20, 2, 2, 60_000) }
                is Work.Block -> engine.skip(w.slot.id)
                is Work.Check -> error("no Check was accepted")
            }
        }
        fun sleep(hours: Int = 24) { clock.time += hours * 3_600_000L }
        private val runs get() = RunStore(progress, practice, feeder, loader, clock, CoroutineScope(Dispatchers.Default), engine)
        suspend fun test(right: Int = 3): String {
            val p = Pack("made-5", title = Both("Tes buatan", "Made test"), clock = ClockKind.ITEM, sections = listOf(PackSection(Both("Bagian", "Part"), count = 5, secondsNext = 40, secondsFirst = 40, source = listOf(Source(banks = listOf("made:test"), skills = listOf("num.percent"))))))
            val id = runs.start(p, RunMode.SIMULATION, 1.0, Lang.EN); val run = runs.open(id)!!; run.begin()
            repeat(5) { n -> clock.time += 20_000; val k = run.question(0, n)!!.key as AnswerKey.Choice; run.answer(Answer.Choice(if (n < right) k.ids else listOf("ABCDE".map { "$it" }.first { it !in k.ids }))); run.submit() }; clock.time += 1_000
            kotlinx.coroutines.withTimeout(10_000) { while (!progress.engine().hasAttempt("run:$id")) kotlinx.coroutines.delay(20) }; return id
        }
        suspend fun openTest(): String = runs.start(Pack("made-5", title = Both("Tes buatan", "Made test"), sections = listOf(PackSection(Both("Bagian", "Part"), count = 5, source = listOf(Source(banks = listOf("made:test"), skills = listOf("num.percent")))))), RunMode.TRAINING, 1.0, Lang.EN)
        suspend fun delete(id: String) = runs.delete(id)

        suspend fun file(includes: Manifest.Includes = Manifest.Includes()): ByteArray = ByteArrayOutputStream().also { backups.write(it, includes) }.toByteArray()
        suspend fun take(file: ByteArray): Restored { reopen(); return backups.read(ByteArrayInputStream(file)) { "Was number $it on the other phone." } }
        suspend fun added(file: ByteArray) = (take(file) as Restored.Done).report
        /** All that the app works out and shows. */
        suspend fun seen(): List<Any?> { val d = progress.engine(); val t = engine.today.first(); return listOf(t.streak.current, t.credit, t.tiers, d.ladders().map { "$it" }, d.skills().map { "$it" }, d.abilities().map { "$it" }, d.cards().map { "$it" }, d.days().map { "$it" }, d.attempts().map { "$it" }, d.rules(), d.targets(), engine.history().map { "$it" }, engine.standing().shift) }
        suspend fun ids(): List<String> = content.useReaderConnection { c -> c.usePrepared("SELECT id FROM item ORDER BY id") { s -> buildList { while (s.step()) add(s.getText(0)) } } }
        suspend fun rows(table: String): Int = progress.useReaderConnection { c -> c.usePrepared("SELECT COUNT(*) FROM `$table`") { it.step(); it.getLong(0).toInt() } }
        suspend fun everything() = BACKUP_TABLES.associate { it.name to rows(it.name) }
    }

    private fun entries(file: ByteArray): Map<String, String> = ZipInputStream(ByteArrayInputStream(file)).use { z -> generateSequence { z.nextEntry }.associate { it.name to z.readBytes().decodeToString() } }
    private fun zip(entries: Map<String, String>): ByteArray = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for ((n, t) in entries) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()) } } }.toByteArray()

    /** Two weeks of a busy person, with something in nearly every table. */
    private suspend fun busy(p: Phone) {
        p.questions(); p.settings.reminder(1_140); p.settings.access { Access(leftHanded = true, moreTime = 1.5) }; p.engine.aim(Target("DAT", Positions.cluster("DAT")?.weights.orEmpty(), null, Bar.ABOVE, true, null))
        repeat(4) { p.day(if (it == 2) Tier.MEDIUM else Tier.LIGHT); p.sleep() }
        val check = p.engine.startCheck(AbilityDomain.NUM, placement = false, slotId = null)
        while (true) { val w = p.engine.checkWork(check, Lang.EN) as? com.assessforge.proedge.core.engine.CheckWork.Ask ?: break; p.clock.time += 30_000; p.engine.answerCheck(w, Answer.Choice((w.question.key as AnswerKey.Choice).ids), 30_000, false, Lang.EN, UUID.randomUUID().toString()) }
        p.test(); val second = p.test(2); p.test(5); p.delete(second); p.engine.aim(Target("DAT", Positions.cluster("DAT")?.weights.orEmpty(), null, Bar.TOP, true, null)); p.sleep(); p.day()
        p.engine.saveExam(ExamPlanRow("plan", "Morning test", p.clock.time + 90_000_000, p.clock.time + 99_000_000, "Asia/Jakarta", true, null, false, p.clock.time), listOf(ExamPartRow("plan", 0, "kf-ver", null, 20)))
        p.progress.review().saveNote(NoteRow("note", "num.percent", null, null, null, "Ten percent first", true, p.clock.time))
        p.progress.interview().save(InterviewRunRow("talk", InterviewMode.VOICE, "voice", "{}", "[\"q1\"]", "EN", 5, 9, EndState.FINISHED))
        p.progress.interview().save(InterviewTakeRow("take", "talk", "q1", 0, 0, 1, "take", 0, 60_000, 90_000, TakeEnd.GOOD, TranscriptState.DONE, "{\"said\":\"my very own words\"}", "{}", "[]", "Slower next time", 6))
        p.progress.interview().save(InterviewRatingRow("take", RatingSource.SELF, null, "{\"clear\":3}", "", 7)); p.progress.interview().save(InterviewWordRow("sekip", "SKIP", 7)); p.progress.interview().save(InterviewFormatRow("voice", "{}"))
        p.engine.saveRule(p.engine.rule().copy(review = 0.3)); p.progress.engine().saveResult(RealResultRow("real", "A real test", "2027-01-02", Band.values().first(), 0.1, 0.2))
        p.progress.progress().saveOwnPack(OwnPackRow("own-1", "{}", 7)); p.progress.personality().save(FormatRow("format", PracticeFormat.TALENTICS, "TAP", "[]", null, 5, 9, true)); val s = p.progress.engine().attempts().first { it.sessionId != null }.sessionId!!; p.progress.review().saveTags(listOf(MistakeRow(s, 0, Mistake.ARITHMETIC_SLIP, TagSource.USER, 7)))
        p.review.useKey(p.ids().first(), AnswerKey.Choice(listOf("E"))); p.progress.personality().save(PersonalityRow("me", "P2", "12345", null, "[]", "EN", "1", 5, 9))
    }

    @Test fun aNewPhoneContinuesWhereTheOldOneStopped() = runBlocking {
        val old = Phone("old"); busy(old); val file = old.file(Manifest.Includes(personality = true, transcripts = true)); val before = old.seen()
        val new = Phone("new", "2027-01-04T02:00:00Z"); new.clock.time = old.clock.time; new.questions(); val report = new.added(file)
        assertEquals("a table that this test leaves empty", emptySet<String>(), old.everything().filterValues { it == 0 }.keys)
        assertEquals(before, new.seen()); assertEquals(old.everything(), new.everything()); assertEquals(0, report.renumbered); assertTrue(report.unknown.isEmpty())
        assertEquals(Merged(old.rows("attempt"), 0), report.of("attempt")); assertEquals(1_140, new.settings.now().reminder); assertEquals(Access(leftHanded = true, moreTime = 1.5), new.settings.now().access)
        assertEquals("my very own words" in "${new.progress.interview().take("take").first()!!.transcriptJson}", true)

        // The same file once more.
        val again = new.added(file); assertEquals(0, again.tables.values.sumOf { it.added }); assertEquals(before, new.seen()); assertEquals(old.everything(), new.everything())
        // The numbers of a pack go on where the old phone was: 1, 3 and now 4.
        new.test(); assertEquals(listOf(1, 3, 4), new.engine.history().filter { it.pack?.id == "made-5" }.map { it.number }.sorted())
    }

    @Test fun twoPhonesOnOneDay() = runBlocking {
        val a = Phone("a"); val b = Phone("b"); a.questions(); b.questions(); b.clock.time += 3_600_000
        a.day(most = 6); b.day(most = 7); a.test(); b.test(); val third = b.test(1); val credits = a.engine.today.first().credit + b.engine.today.first().credit; val answers = a.rows("attempt") + b.rows("attempt")
        val report = a.added(b.file()); assertEquals(answers, a.rows("attempt")); assertEquals(credits, a.engine.today.first().credit); assertEquals(1, a.rows("day_plan")); assertEquals(1, report.renumbered + 0)
        assertEquals("the plan of this phone stays as it is", a.engine.today.first().plan.slots.map { it.id }.toSet().size, a.rows("plan_slot"))
        val times = a.progress.engine().attempts().map { it.answeredAt }; assertEquals("in the order of the clock", times.sorted(), times); assertEquals((1L..answers).toList(), a.progress.engine().attempts().map { it.seq })
        val runs = a.engine.history().filter { it.pack?.id == "made-5" }; assertEquals(listOf(1, 2, 3), runs.map { it.number }.sorted()); val moved = runs.single { it.number == 3 }.id; assertNotEquals(third, moved); assertEquals("Was number 1 on the other phone.", a.progress.progress().run(moved)!!.note)
        // And back: both phones know the same then, apart from the plan of the day.
        b.clock.time = a.clock.time; b.added(a.file()); assertEquals(a.progress.engine().attempts(), b.progress.engine().attempts()); assertEquals(a.progress.engine().skills(), b.progress.engine().skills()); assertEquals(credits, b.engine.today.first().credit)
        // Working everything out again gives the same.
        val seen = a.seen(); a.settings.forgetDerived(); a.reopen(); assertEquals(seen, a.seen())
    }

    @Test fun whatHasBegunStaysOnThisPhone() = runBlocking {
        val a = Phone("a"); a.questions(); a.test(); val open = a.openTest(); val file = a.file(); val b = Phone("b"); b.questions(); b.added(file); assertNull(b.progress.progress().run(open)); assertEquals(1, b.rows("pack_run")); assertEquals(2, b.test().let { b.progress.progress().run(it)!!.runNo }.coerceAtMost(3) - 1)
        // A questionnaire that was open here is finished by the one that was finished there.
        val half = PersonalityRow("me", "P2", "12", null, "[]", "EN", "1", 5, null); a.progress.personality().save(half); b.progress.personality().save(half.copy(answers = "12345", finishedAt = 9)); a.added(b.file(Manifest.Includes(personality = true))); assertEquals("12345", a.progress.personality().attempt("me")!!.answers)
        b.added(a.file(Manifest.Includes(personality = true))); assertEquals(9L, b.progress.personality().attempt("me")!!.finishedAt)
    }

    @Test fun theUsersOwnKeyComesBackWithTheBook() = runBlocking {
        val a = Phone("a"); a.questions(); val ids = a.ids(); val (x, y, z) = ids; val key = AnswerKey.Choice(listOf("E")); val other = AnswerKey.Choice(listOf("D"))
        a.review.useKey(x, other); a.review.useKey(x, key); a.review.retire(y); val undo = a.review.useKey(z, key); a.review.undo(undo); assertEquals(2, a.rows("user_decision"))
        val b = Phone("b"); b.added(a.file()); assertEquals(2, b.rows("user_decision")); b.questions(); assertEquals(2, b.review.applyDecisions()); assertEquals(0, b.review.applyDecisions())
        assertEquals(KeyOrigin.USER, b.content.items().item(x)!!.activeKeyOrigin); assertEquals(key, QuestionStore(b.content).load(x, Lang.EN)!!.key); assertEquals(ItemStatus.RETIRED, b.content.items().item(y)!!.status); assertEquals(a.content.items().item(z)!!.status, b.content.items().item(z)!!.status)
    }

    @Test fun nothingPrivateGoesAlongUnasked() = runBlocking {
        val p = Phone("old"); busy(p); val file = p.file(); val all = entries(file); val text = all.values.joinToString("\n")
        assertFalse("personality_attempt.jsonl" in all); assertFalse("my very own words" in text); assertTrue("Slower next time" in text); assertTrue("\"transcriptState\":\"FACTS\"" in all.getValue("interview_take.jsonl"))
        assertFalse("a question went along", "how many" in text); assertFalse("an option went along", Regex("(apples|boats|candles|doors) \\d+ [A-E]") in text)
        assertEquals(setOf("manifest.json", "settings.jsonl") + BACKUP_TABLES.map { "${it.name}.jsonl" } - "personality_attempt.jsonl", all.keys)
        val new = Phone("new"); new.added(file); assertNull(new.progress.interview().take("take").first()!!.transcriptJson); assertEquals(0, new.rows("personality_attempt"))
    }

    @Test fun aBrokenFileChangesNothing() = runBlocking {
        val p = Phone("old"); p.questions(); p.day(most = 5); p.test(); val good = p.file(); val parts = entries(good); val q = Phone("new"); q.questions(); q.day(most = 4); val before = q.everything()
        suspend fun refused(why: BackupRefusal, file: ByteArray) { assertEquals(Restored.Refused(why), q.take(file)); assertEquals(before, q.everything()); assertFalse(File(q.folder, "backup").exists()) }
        fun with(name: String, text: String) = zip(parts + (name to text))
        val manifest = Manifest.read(parts.getValue("manifest.json"))!!
        refused(BackupRefusal.NO_BACKUP, "%PDF-1.4 not a zip at all".toByteArray()); refused(BackupRefusal.NO_BACKUP, zip(mapOf("readme.txt" to "hello"))); refused(BackupRefusal.NO_BACKUP, ByteArray(0))
        refused(BackupRefusal.DAMAGED, with("attempt.jsonl", parts.getValue("attempt.jsonl").replaceFirst("SCORED", "RAPID_"))); refused(BackupRefusal.DAMAGED, zip(parts - "item.jsonl")); refused(BackupRefusal.DAMAGED, good.copyOf(good.size / 2))
        refused(BackupRefusal.DAMAGED, with("../evil.jsonl", "{}\n")); refused(BackupRefusal.DAMAGED, with("/etc/evil", "x"))
        refused(BackupRefusal.NEWER, with("manifest.json", manifest.copy(schema = ProgressDatabase.VERSION + 1).write())); refused(BackupRefusal.NEWER, with("manifest.json", manifest.copy(format = 2).write()))
        // Whole, but with a word or a number that this app cannot read. Nobody would notice before the next start.
        fun forged(table: String, change: (String) -> String): ByteArray { val t = change(parts.getValue("$table.jsonl")); val sum = java.security.MessageDigest.getInstance("SHA-256").digest(t.toByteArray()).joinToString("") { "%02x".format(it) }; return zip(parts + ("$table.jsonl" to t) + ("manifest.json" to manifest.copy(tables = manifest.tables + (table to Manifest.Part(t.count { it == '\n' }, sum))).write())) }
        refused(BackupRefusal.DAMAGED, forged("attempt") { it.replaceFirst("\"SCORED\"", "\"NONSENSE\"") }); refused(BackupRefusal.DAMAGED, forged("item") { it.replaceFirst("\"position\":0", "\"position\":\"zero\"") }); refused(BackupRefusal.DAMAGED, forged("session") { "" }); refused(BackupRefusal.DAMAGED, forged("item") { "not json\n" })
        // A part that this app does not know is left out, and the user hears about it.
        val more = q.added(with("from_the_future.jsonl", "{}\n")); assertEquals(listOf("from_the_future.jsonl"), more.unknown); assertEquals(p.rows("attempt") + before.getValue("attempt"), q.rows("attempt"))
    }

    @Test fun everyTableIsEitherInTheFileOrHasAReason() = runBlocking {
        val p = Phone("old"); val all = p.progress.useReaderConnection { c -> c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name <> 'android_metadata'") { s -> buildSet { while (s.step()) add(s.getText(0)) } } }
        assertEquals(all, BACKUP_TABLES.map { it.name }.toSet() + NOT_IN_BACKUP.keys); assertTrue(BACKUP_TABLES.none { it.name in NOT_IN_BACKUP })
    }
}
