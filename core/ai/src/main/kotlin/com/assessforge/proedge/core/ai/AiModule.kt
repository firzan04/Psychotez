package com.assessforge.proedge.core.ai

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.VisibleForTesting
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import id.psychotez.ai.AiPlace
import id.psychotez.ai.ClaudeWire
import id.psychotez.ai.HomeWire
import java.io.File
import java.time.Duration
import javax.inject.Singleton
import okhttp3.Dns
import okhttp3.OkHttpClient

/** The ways to other computers. Each has its own client, so that the open line at home can never carry a key. */
internal class AiLines(private val claude: CloudLine, private val gemini: CloudLine, val home: HomeLine, val now: () -> Long) {
    fun cloud(place: AiPlace) = if (place == AiPlace.CLAUDE) claude else gemini
    /** How long an answer may be. Larger models count their thinking as well. */
    fun room(place: AiPlace) = if (place == AiPlace.HOME) HomeWire.ROOM else ClaudeWire.ROOM
}

/** A computer has no Keystore and no model, so the tests of the screens put their own parts here. Empty in the app. */
@VisibleForTesting
object AiStandIns {
    var opener: ModelOpener? = null
    var locker: Locker? = null
    var cloud: OkHttpClient? = null
    /** Which address a name leads to, for the line at home. */
    var names: Dns? = null
    var pause: (suspend (Long) -> Unit)? = null
    var memoryGb: Double? = null
    var speaker: LiveSpeaker? = null
    fun clear() { speaker = null; opener = null; locker = null; cloud = null; names = null; pause = null; memoryGb = null }
}

@Module
@InstallIn(SingletonComponent::class)
internal object AiModule {
    @Provides @Singleton fun settings(@ApplicationContext context: Context) = AiSettings(context)
    @Provides @Singleton fun models(@ApplicationContext context: Context) = ModelList(File(context.filesDir, "config/ai_models.json"))
    @Provides @Singleton fun keys(@ApplicationContext context: Context) = KeySafe(File(context.noBackupFilesDir, "keys"), AiStandIns.locker ?: ChipLocker)
    @Provides fun opener(@ApplicationContext context: Context): ModelOpener = AiStandIns.opener ?: LlamaOpener(context)
    @Provides fun memory(@ApplicationContext context: Context) = PhoneMemory { AiStandIns.memoryGb ?: (ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem / 1e9) }
    @Provides @Singleton fun lines(keys: KeySafe, list: ModelList): AiLines {
        fun line(client: OkHttpClient) = AiStandIns.pause?.let { Line(client, it) } ?: Line(client)
        val cloud = line(AiStandIns.cloud ?: Line.cloudClient())
        return AiLines(CloudLine(AiPlace.CLAUDE, cloud, keys) { list.now.value.info(AiPlace.CLAUDE) }, CloudLine(AiPlace.GEMINI, cloud, keys) { list.now.value.info(AiPlace.GEMINI) }, HomeLine(line(Line.homeClient(AiStandIns.names ?: Dns.SYSTEM))), System::currentTimeMillis)
    }
    /** A conversation has no end that a timeout could know. */
    @Provides fun live(): LiveClient = LiveClient((AiStandIns.cloud ?: Line.cloudClient()).newBuilder().readTimeout(Duration.ZERO).callTimeout(Duration.ZERO).pingInterval(Duration.ofSeconds(20)).build()) { scope -> AiStandIns.speaker ?: TrackSpeaker(scope) }
}
