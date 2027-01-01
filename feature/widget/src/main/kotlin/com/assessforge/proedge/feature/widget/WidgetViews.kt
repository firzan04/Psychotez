package com.assessforge.proedge.feature.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.assessforge.proedge.ui.AppColors
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.engine.Tier
import id.psychotez.widget.WidgetState
import java.time.Instant
import java.util.Locale

/** The colours of the app. They follow the light or dark setting of the phone. */
private object Ink {
    private fun of(pick: (AppColors) -> Color): ColorProvider = ColorProvider(day = pick(AppColors.Light), night = pick(AppColors.Dark))
    val card = of { it.surface }; val text = of { it.ink }; val soft = of { it.inkSoft }; val outline = of { it.outline }; val accent = of { it.accent }; val onAccent = of { it.onAccent }; val good = of { it.good }
    val ground = of { it.outline.copy(alpha = 0.35f).compositeOver(it.surface) }; val past = of { it.accent.copy(alpha = 0.72f).compositeOver(it.surface) }
}

@Composable
private fun Words(text: String, sp: Float, color: ColorProvider = Ink.text, bold: Boolean = false, centre: Boolean = false, modifier: GlanceModifier = GlanceModifier) =
    Text(text, modifier, TextStyle(color, sp.sp, if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = if (centre) TextAlign.Center else null), maxLines = 1)
@Composable
private fun Sign(icon: Int, color: ColorProvider, size: Dp) = Image(ImageProvider(icon), null, GlanceModifier.size(size), colorFilter = ColorFilter.tint(color))

/** The ground of every widget. A tap beside the buttons opens the Today page. */
@Composable
private fun Card(spoken: String, pad: Int, content: @Composable () -> Unit) {
    val context = LocalContext.current
    Box(
        GlanceModifier.fillMaxSize().appWidgetBackground().background(ImageProvider(R.drawable.widget_card), ContentScale.FillBounds, ColorFilter.tint(Ink.card)).clickable(actionStartActivity(WidgetTap.TODAY.intent(context))).semantics { contentDescription = spoken }.padding(pad.dp),
        Alignment.Center, content,
    )
}

/** How today stands, as a sign and in words. */
@Composable
private fun Head(w: WidgetWords, look: Look?, under: @Composable () -> Unit = {}) = Row(verticalAlignment = Alignment.CenterVertically) {
    val (icon, color) = when (w.line) {
        WidgetState.Line.DONE -> UiR.drawable.ic_tick to Ink.good; WidgetState.Line.REST -> UiR.drawable.ic_dash to Ink.soft; WidgetState.Line.OPEN -> R.drawable.widget_circle to Ink.accent
        WidgetState.Line.START -> UiR.drawable.ic_play to Ink.accent; WidgetState.Line.OLD -> R.drawable.widget_renew to Ink.accent
    }
    Sign(icon, color, (SIGN - 6).dp); Spacer(GlanceModifier.width(6.dp))
    Column { look?.lines?.forEachIndexed { i, l -> Words(l, look.sp, if (i == 0) Ink.text else Ink.soft, bold = i == 0) }; under() }
}

@Composable
private fun Press(tap: WidgetTap, label: String?, sp: Float, spoken: String, main: Boolean, modifier: GlanceModifier, icon: Int? = null, short: String = "") {
    val color = if (main) Ink.onAccent else Ink.accent
    Box(modifier.background(ImageProvider(if (main) R.drawable.widget_button else R.drawable.widget_button_line), ContentScale.FillBounds, ColorFilter.tint(if (main) Ink.accent else Ink.outline)).clickable(actionStartActivity(tap.intent(LocalContext.current))).semantics { contentDescription = spoken }, Alignment.Center) {
        if (label != null) Words(label, sp, color, bold = true) else if (icon != null) Sign(icon, color, 24.dp) else Words(short, sp, color, bold = true)
    }
}

@Composable
internal fun StreakView(state: WidgetState?, now: Instant) {
    val context = LocalContext.current; val w = WidgetWords(words(context, state), state, now); val size = LocalSize.current; val look = PaintRuler(context).streak(w, size.width.value, size.height.value)
    Card(w.spoken(week = false), 2) { Head(w, look.head) { look.exam?.let { Words(w.exam.orEmpty(), it, Ink.soft) } } }
}

@Composable
internal fun TodayView(state: WidgetState?, now: Instant) {
    val context = LocalContext.current; val w = WidgetWords(words(context, state), state, now); val size = LocalSize.current; val look = PaintRuler(context).today(w, size.width.value, size.height.value)
    Card(w.spoken(week = false), look.pad) {
        Column(GlanceModifier.fillMaxSize()) {
            if (w.old) Box(GlanceModifier.fillMaxWidth().defaultWeight(), Alignment.Center) { Head(w, look.head) }
            else Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                if (look.ring > 0 && state != null) { Ring(state, w, look); Spacer(GlanceModifier.width(12.dp)) }
                Column(GlanceModifier.defaultWeight()) {
                    Head(w, look.head)
                    look.mark?.let { Spacer(GlanceModifier.height(4.dp)); Row(GlanceModifier.fillMaxWidth()) { w.marks.forEachIndexed { i, m -> Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) { Day(m, it.dp); look.letters?.let { sp -> Words(w.letters[i], sp, Ink.soft, centre = true) } } } } }
                    look.next?.let { Spacer(GlanceModifier.height(2.dp)); Words(w.next.orEmpty(), it, Ink.soft) }
                }
            }
            Spacer(GlanceModifier.height((look.pad - 2).dp))
            Row(GlanceModifier.fillMaxWidth().height(look.button.dp)) {
                Tier.entries.forEachIndexed { i, tier -> if (i > 0) Spacer(GlanceModifier.width(GAP.dp)); Press(WidgetTap.of(tier), w.tiers[i].first.takeIf { look.labels != null }, look.labels ?: 12f, w.spokenTier(tier), main = false, GlanceModifier.defaultWeight().height(look.button.dp), short = w.tiers[i].second) }
            }
        }
    }
}

@Composable
private fun Ring(s: WidgetState, w: WidgetWords, look: TodayLook) = Box(GlanceModifier.size(look.ring.dp), Alignment.Center) {
    Sign(RINGS[0], Ink.ground, look.ring.dp); if (s.tenths > 0) Sign(RINGS[s.tenths], if (s.done) Ink.good else Ink.accent, look.ring.dp)
    if (s.done) Sign(UiR.drawable.ic_tick, Ink.good, (look.ring * 0.5f).dp) else look.ringText?.let { Words(w.share, it, bold = true, centre = true) }
}
private val RINGS = listOf(R.drawable.widget_ring_0, R.drawable.widget_ring_1, R.drawable.widget_ring_2, R.drawable.widget_ring_3, R.drawable.widget_ring_4, R.drawable.widget_ring_5, R.drawable.widget_ring_6, R.drawable.widget_ring_7, R.drawable.widget_ring_8, R.drawable.widget_ring_9, R.drawable.widget_ring_10)

@Composable
private fun Day(mark: Mark, size: Dp) = Box(GlanceModifier.size(size), Alignment.Center) {
    when (mark) {
        Mark.DONE -> { Sign(R.drawable.widget_disc, Ink.good, size); Sign(UiR.drawable.ic_tick, Ink.card, size * 0.7f) }
        Mark.PENDING -> Sign(R.drawable.widget_circle, Ink.accent, size); Mark.MISSED -> Sign(R.drawable.widget_circle, Ink.outline, size)
        Mark.REST -> Sign(UiR.drawable.ic_dash, Ink.soft, size * 0.8f); Mark.FROZEN -> Sign(UiR.drawable.ic_snow, Ink.accent, size * 0.9f); Mark.NONE -> Sign(R.drawable.widget_dot, Ink.outline, size)
    }
}

@Composable
internal fun WeekView(state: WidgetState?, now: Instant) {
    val context = LocalContext.current; val w = WidgetWords(words(context, state), state, now); val size = LocalSize.current; val look = PaintRuler(context).week(w, size.width.value, size.height.value)
    Card(w.spoken(week = true), PAD + 4) {
        Column(GlanceModifier.fillMaxSize()) {
            if (look.bars > 0) { Head(w, look.head); Spacer(GlanceModifier.height(GAP.dp)) }
            Box(GlanceModifier.fillMaxWidth().defaultWeight(), if (look.bars > 0) Alignment.BottomCenter else Alignment.Center) { if (look.bars > 0) Bars(w, look) else Head(w, look.head) }
            if (look.facts.isNotEmpty()) { Spacer(GlanceModifier.height(GAP.dp)); Column(GlanceModifier.fillMaxWidth()) { for (f in look.facts) Words(f, look.factSp, if (f == w.today) Ink.text else Ink.soft) } }
            Spacer(GlanceModifier.height(GAP.dp))
            Row(GlanceModifier.fillMaxWidth().height(48.dp)) {
                if (w.open) { Press(WidgetTap.CONTINUE, w.go.takeIf { look.labels != null }, look.labels ?: 12f, w.go, main = true, GlanceModifier.defaultWeight().height(48.dp), UiR.drawable.ic_play); Spacer(GlanceModifier.width(GAP.dp)) }
                Press(WidgetTap.MORE, w.more.takeIf { look.labels != null }, look.labels ?: 12f, w.more, main = !w.open, GlanceModifier.defaultWeight().height(48.dp), UiR.drawable.ic_add)
            }
        }
    }
}

/** Seven bars from boxes. Only the longest day and today carry their number. */
@Composable
private fun Bars(w: WidgetWords, look: WeekLook) = Column(GlanceModifier.fillMaxWidth()) {
    val most = w.minutes.max().coerceAtLeast(1); val best = w.minutes.indexOf(most)
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        w.minutes.forEachIndexed { i, m ->
            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (look.number != null && m > 0 && (i == best || i == w.minutes.lastIndex)) Words("$m", look.number, bold = true, centre = true)
                Box(GlanceModifier.width(BAR.dp).height(if (m == 0) 2.dp else (look.bars * m / most).coerceAtLeast(4f).dp).background(ImageProvider(R.drawable.widget_bar), ContentScale.FillBounds, ColorFilter.tint(if (m == 0) Ink.ground else if (i == w.minutes.lastIndex) Ink.accent else Ink.past))) {}
            }
        }
    }
    look.day?.let { sp -> Row(GlanceModifier.fillMaxWidth()) { w.letters.forEach { Words(it, sp, Ink.soft, centre = true, modifier = GlanceModifier.defaultWeight()) } } }
}
private const val BAR = 18

/** The context in the language that the state was written in, so that a widget never mixes two languages. */
private fun words(context: Context, s: WidgetState?): Context = if (s == null) context else context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(s.language)) })
