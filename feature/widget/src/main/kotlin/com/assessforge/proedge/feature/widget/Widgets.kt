package com.assessforge.proedge.feature.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.HomeWidget
import com.assessforge.proedge.core.session.SessionClock
import dagger.Binds
import dagger.Module
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.engine.Tier
import id.psychotez.engine.trainingDay
import id.psychotez.engine.trainingEnd
import id.psychotez.widget.WidgetState
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What a tap on a widget asks for. Every intent names the app's own page, and the app decides what is possible now. */
enum class WidgetTap {
    TODAY, LIGHT, MEDIUM, BOLD, CONTINUE, MORE;

    val tier: Tier? get() = when (this) { LIGHT -> Tier.LIGHT; MEDIUM -> Tier.MEDIUM; BOLD -> Tier.BOLD; else -> null }
    fun intent(context: Context): Intent = Intent(ACTION).setComponent(context.packageManager.getLaunchIntentForPackage(context.packageName)?.component ?: ComponentName(context.packageName, "")).putExtra(NAME, name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    companion object {
        private const val ACTION = "com.assessforge.proedge.WIDGET"; private const val NAME = "tap"
        fun of(tier: Tier) = entries.first { it.tier == tier }
        /** Null for an intent that did not come from a widget, and for one that Android brings back from the list of recent apps. */
        fun read(intent: Intent?): WidgetTap? = if (intent == null || intent.action != ACTION || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) null else entries.find { it.name == intent.getStringExtra(NAME) }
    }
}

/** The one small file that the widgets read. They never open a database. */
object WidgetFile {
    private val STATE = stringPreferencesKey("state"); private val PREVIEW = stringPreferencesKey("preview")
    /** One for each file, as DataStore demands. */
    private val stores = ConcurrentHashMap<File, DataStore<Preferences>>()
    private fun of(context: Context): DataStore<Preferences> = stores.computeIfAbsent(place(context)) { file -> PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) { file } }
    fun place(context: Context) = File(context.applicationContext.filesDir, "datastore/widget.preferences_pb")

    /** Goes up when the widgets shall read the file again. That is not after every answer. */
    val turn = MutableStateFlow(0)
    suspend fun read(context: Context): WidgetState? = WidgetState.read(of(context).data.first()[STATE])
    suspend fun write(context: Context, s: WidgetState) { of(context).edit { it[STATE] = s.write() } }
    suspend fun preview(context: Context): String? = of(context).data.first()[PREVIEW]
    suspend fun preview(context: Context, mark: String) { of(context).edit { it[PREVIEW] = mark } }
}

internal abstract class AppWidget(private val view: @Composable (WidgetState?, Instant) -> Unit) : GlanceAppWidget(R.layout.widget_error) {
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Single
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = WidgetFile.read(context)
        provideContent { val turn by WidgetFile.turn.collectAsState(); val state by produceState(first, turn) { value = WidgetFile.read(context) }; view(state, Instant.now()) }
    }
    /** For the list of widgets on Android 15 and later. The numbers are invented. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) = provideContent { Instant.now().let { view(sample(it, language(context)), it) } }
    override fun onCompositionError(context: Context, glanceId: GlanceId, appWidgetId: Int, throwable: Throwable) { Log.e("Widget", "a widget could not be drawn", throwable); super.onCompositionError(context, glanceId, appWidgetId, throwable) }
}

internal class StreakWidget : AppWidget({ s, now -> StreakView(s, now) })
internal class TodayWidget : AppWidget({ s, now -> TodayView(s, now) })
internal class WeekWidget : AppWidget({ s, now -> WeekView(s, now) })

/** The first widget on the home screen asks for its numbers, because nobody kept them until now. */
abstract class AppWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) { super.onEnabled(context); context.widgets().showSoon() }
}
class StreakReceiver : AppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = StreakWidget() }
class TodayReceiver : AppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TodayWidget() }
class WeekReceiver : AppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeekWidget() }

/** The clock, the time zone or the language of the phone was changed. */
class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED)) return
        val wait = goAsync(); context.widgets().showSoon(newDay = true) { wait?.finish() }
    }
}

@EntryPoint @InstallIn(SingletonComponent::class)
interface WidgetsEntry { fun widgets(): Widgets }
private fun Context.widgets() = EntryPointAccessors.fromApplication(this, WidgetsEntry::class.java).widgets()

internal fun language(context: Context): String = if (ContextCompat.getContextForLanguage(context).resources.configuration.locales[0].language in setOf("in", "id")) "id" else "en"
/** Invented numbers, for the list of widgets. */
fun sample(now: Instant, language: String) = WidgetState(
    dayKey = trainingDay(now).toString(), language = language, streak = 12, freezes = 1, tier = null, creditSeconds = 1080, goalSeconds = 1800, dueReviews = 4,
    lastSeven = listOf("DONE", "DONE", "REST", "DONE", "FROZEN", "DONE", "PENDING"), minutes = listOf(32, 12, 0, 45, 0, 28, 18), nextDomain = "NUM", examOpensAt = now.plus(Duration.ofDays(12)).toEpochMilli(), canResume = true, open = true,
)

/** Keeps the file of the widgets up to date, and tells the launcher when it is worth drawing them again. */
@Singleton
class Widgets @Inject constructor(@param:ApplicationContext private val context: Context, private val engine: EngineStore, private val clock: SessionClock) : HomeWidget {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("Widget", "the widgets were not updated", e) })
    private val lock = Mutex(); private var drawn = Long.MIN_VALUE / 2
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(context)

    override fun placed(): Boolean = RECEIVERS.any { manager?.getAppWidgetIds(ComponentName(context, it))?.isNotEmpty() == true }
    override fun pin(): Boolean = try { manager?.isRequestPinAppWidgetSupported == true && manager.requestPinAppWidget(ComponentName(context, TodayReceiver::class.java), null, null as PendingIntent?) } catch (_: IllegalStateException) { false } // the app is not in front

    /** Follows the results for as long as the app runs. The first value of each is what the file already knows. */
    suspend fun keep() = merge(engine.snapshot.drop(1).map { }, engine.exams.drop(1).map { }).conflate().collect { try { if (placed()) { if (clock.elapsed() - drawn >= LONG_SESSION) show() else lock.withLock { store() } } } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Widget", "the widgets were not updated", e) } }

    /** At the end of a session, and when the app goes into the background. */
    fun showSoon(newDay: Boolean = false, onDone: () -> Unit = {}) { scope.launch { try { if (placed()) { show(); plan(if (newDay) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP) }; previews() } finally { onDone() } } }
    suspend fun show() {
        lock.withLock { store(); drawn = clock.elapsed() }
        WidgetFile.turn.value++; StreakWidget().updateAll(context); TodayWidget().updateAll(context); WeekWidget().updateAll(context)
    }
    private suspend fun store() = WidgetFile.write(context, engine.widget(language(context)))

    /** A few minutes into the next training day. Android may bring it later, so the widgets look at the day themselves too. */
    private fun plan(how: ExistingWorkPolicy) {
        val now = Instant.ofEpochMilli(clock.wall()); val wait = Duration.between(now, trainingEnd(trainingDay(now))).plusMinutes(5)
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, how, OneTimeWorkRequestBuilder<WidgetDayWorker>().setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS).build())
    }
    internal suspend fun nextDay() { if (placed()) try { show() } finally { plan(ExistingWorkPolicy.APPEND_OR_REPLACE) } }

    /** Android 15 and later show a real picture in the list of widgets. It is drawn once for each version and language. */
    private suspend fun previews() {
        if (Build.VERSION.SDK_INT < 35) return; val mark = "${context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode}-${language(context)}"; if (WidgetFile.preview(context) == mark) return
        val g = GlanceAppWidgetManager(context); val all = RECEIVERS.map { g.setWidgetPreviews(it.kotlin) }; if (all.all { it == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) WidgetFile.preview(context, mark)
    }

    companion object { const val WORK = "widget-day"; private const val LONG_SESSION = 30_000L; val RECEIVERS: List<Class<out GlanceAppWidgetReceiver>> = listOf(StreakReceiver::class.java, TodayReceiver::class.java, WeekReceiver::class.java) }
}

@HiltWorker
class WidgetDayWorker @AssistedInject constructor(@Assisted context: Context, @Assisted parameters: WorkerParameters, private val widgets: Widgets) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try { widgets.nextDay(); Result.success() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Widget", "no new day for the widgets", e); Result.success() }
}

@Module @InstallIn(SingletonComponent::class)
internal interface WidgetModule { @Binds fun widget(w: Widgets): HomeWidget }
