package com.assessforge.proedge

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.View.MeasureSpec.makeMeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.feature.widget.StreakReceiver
import com.assessforge.proedge.feature.widget.TodayReceiver
import com.assessforge.proedge.feature.widget.WeekReceiver
import com.assessforge.proedge.feature.widget.WidgetFile
import com.assessforge.proedge.feature.widget.sample
import id.psychotez.engine.trainingDay
import id.psychotez.widget.WidgetState
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Draws the widgets as a launcher does, in the sizes that a home screen can give them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "xhdpi")
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val now = Instant.now()
    private class Kind(val name: String, val make: () -> GlanceAppWidgetReceiver, vararg val sizes: Pair<Int, Int>)
    private val kinds = listOf(
        Kind("streak", ::StreakReceiver, 110 to 40, 110 to 102, 169 to 102, 330 to 102), Kind("today", ::TodayReceiver, 180 to 110, 250 to 110, 330 to 110, 250 to 205, 364 to 205, 364 to 420), Kind("week", ::WeekReceiver, 250 to 250, 330 to 300, 364 to 420),
    )
    private fun states(language: String): Map<String, WidgetState?> = sample(now, language).let { s ->
        val done = s.copy(tier = "MEDIUM", creditSeconds = 1900, lastSeven = s.lastSeven.dropLast(1) + "DONE", done = true, open = false, dueReviews = 0)
        mapOf(
            "open" to s, "done" to done, "rest" to s.copy(streak = 148, creditSeconds = 0, lastSeven = s.lastSeven.dropLast(1) + "REST", minutes = s.minutes.dropLast(1) + 0, canResume = false, nextDomain = "IND", examOpensAt = now.plus(Duration.ofDays(120)).toEpochMilli()),
            "start" to WidgetState(dayKey = s.dayKey, language = language, goalSeconds = 600, lastSeven = List(6) { "" } + "PENDING", minutes = List(7) { 0 }, open = true), "old" to done.copy(dayKey = trainingDay(now).minusDays(1).toString()), "none" to null,
        )
    }

    private fun draw(kind: Kind, size: Pair<Int, Int>, state: WidgetState?): View {
        val (w, h) = size; val density = context.resources.displayMetrics.density; val frame = FrameLayout(context)
        runBlocking { if (state == null) WidgetFile.place(context).delete() else WidgetFile.write(context, state) }
        val view = runBlocking { kind.make().glanceAppWidget.compose(context, size = DpSize(w.dp, h.dp)) }.apply(context, frame); frame.addView(view)
        frame.measure(makeMeasureSpec((w * density).toInt(), EXACTLY), makeMeasureSpec((h * density).toInt(), EXACTLY)); frame.layout(0, 0, frame.measuredWidth, frame.measuredHeight); return frame
    }
    /** On Android 11 an empty text only keeps a place open. */
    private fun texts(v: View): List<TextView> = if (v is TextView) listOfNotNull(v.takeIf { it.text.isNotEmpty() && it.visibility == View.VISIBLE }) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
    private fun words(v: View) = texts(v).map { it.text.toString() }
    private fun clicks(v: View): List<View> = listOfNotNull(v.takeIf { it.hasOnClickListeners() }) + if (v is ViewGroup) (0 until v.childCount).flatMap { clicks(v.getChildAt(it)) } else emptyList()
    /** What TalkBack reads for a place to tap: its own words, or else the first ones inside it. */
    private fun said(v: View): String? = v.contentDescription?.toString() ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { said(g.getChildAt(it)) } }
    /** Every text is complete and inside the widget. */
    private fun fits(what: String, root: View) = texts(root).mapNotNull { t ->
        val box = Rect(0, 0, t.width, t.height); (root as ViewGroup).offsetDescendantRectToMyCoords(t, box); val l = t.layout; val need = l?.let { l.getLineWidth(0) } ?: 0f
        if (l == null || l.getEllipsisCount(0) > 0 || l.height > t.height || need > t.width + 1 || box.left < 0 || box.top < 0 || box.right > root.width || box.bottom > root.height) "$what: '${t.text}' needs ${need.toInt()}x${l?.height} and has ${t.width}x${t.height} at $box of ${root.width}x${root.height}" else null
    }

    private fun sheet(name: String, language: String, every: Boolean = false): List<String> {
        val bad = ArrayList<String>(); val gap = 24; val rows = ArrayList<List<View>>()
        for (kind in kinds) for (size in if (every) kind.sizes.asList() else listOf(kind.sizes.first(), kind.sizes.last())) rows += states(language).map { (state, s) -> draw(kind, size, s).also { v -> bad += fits("$name ${kind.name} ${size.first}x${size.second} $state", v) } }
        val image = createBitmap(rows.maxOf { r -> r.sumOf { it.width + gap } } + gap, rows.sumOf { it[0].height + gap } + gap); val c = Canvas(image); c.drawColor(0xFF7A8CA5.toInt()); var y = gap
        for (row in rows) { var x = gap; for (v in row) { c.save(); c.translate(x.toFloat(), y.toFloat()); c.clipRect(0, 0, v.width, v.height); v.draw(c); c.restore(); x += v.width + gap }; y += row[0].height + gap }
        File(System.getProperty("screens.out")!!).apply { mkdirs() }.resolve("w-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; return bad
    }

    @Test fun english() = assertEquals(emptyList<String>(), sheet("en", "en", every = true))
    @Test fun indonesianAtNight() { RuntimeEnvironment.setQualifiers("+in-night"); assertEquals(emptyList<String>(), sheet("id", "id")) }
    @Test fun largeLetters() { RuntimeEnvironment.setFontScale(2f); assertEquals(emptyList<String>(), sheet("en-large", "en") + sheet("id-large", "id")) }
    @Test fun everyWidgetAndButtonSaysWhatItDoes() {
        val s = sample(now, "en"); val week = clicks(draw(kinds[2], 250 to 250, s)).map(::said)
        assertEquals(listOf("Continue", "Practise more"), week.drop(1)); assertTrue(week[0], week[0]!!.startsWith("12 days · not yet today. 18 minutes today. Minutes per day: ") && week[0]!!.endsWith("4 reviews due. Worth your time: Numerical. Opens in 12 days"))
        assertEquals(listOf("12 days · not yet today. 18 minutes today. Worth your time: Numerical. Opens in 12 days", "Practise Light today", "Practise Medium today", "Practise Bold today"), clicks(draw(kinds[1], 180 to 110, s)).map(::said))
    }
    @Test fun yesterdayIsNeverShownAsToday() {
        for (kind in kinds) for (size in kind.sizes) { val seen = words(draw(kind, size, states("en")["old"])).joinToString(" "); assertTrue("${kind.name} $size: $seen", "Open" in seen && "day" !in seen && "%" !in seen && "done" !in seen && "finished" !in seen) }
    }
    @Config(sdk = [30]) @Test fun android11() = assertEquals(emptyList<String>(), sheet("en-11", "en"))
}
