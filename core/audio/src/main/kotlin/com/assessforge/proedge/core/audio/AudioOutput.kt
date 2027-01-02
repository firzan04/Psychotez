package com.assessforge.proedge.core.audio

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioRoute { WIRED, USB, BLUETOOTH, SPEAKER, OTHER }
enum class FocusState { NONE, HELD, DUCKED, PAUSED, LOST }

internal val SPEECH_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
private val EFFECT_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

private fun format(sampleRate: Int) = AudioFormat.Builder()
    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()

/** Knows where the sound comes out, and follows plugging and unplugging. */
internal class AudioRoutes(private val manager: AudioManager) {
    private val mutableRoute = MutableStateFlow(current())
    val route: StateFlow<AudioRoute> = mutableRoute.asStateFlow()

    /** The rate at which the phone mixes sound, 48000 Hz on most phones. Tones made at this rate start fastest. */
    val sampleRate: Int = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 8_000..192_000 } ?: 48_000

    init {
        manager.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { mutableRoute.value = current() }
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { mutableRoute.value = current() }
            },
            Handler(Looper.getMainLooper()),
        )
    }

    /** Android sends media to the newest external device. With several plugged in, this order is right for most phones. */
    private fun current(): AudioRoute {
        val types = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        return when {
            types.any { it == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it == AudioDeviceInfo.TYPE_BLE_HEADSET || it == AudioDeviceInfo.TYPE_BLE_SPEAKER } -> AudioRoute.BLUETOOTH
            types.any { it == AudioDeviceInfo.TYPE_USB_HEADSET || it == AudioDeviceInfo.TYPE_USB_DEVICE } -> AudioRoute.USB
            types.any { it == AudioDeviceInfo.TYPE_WIRED_HEADSET || it == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it == AudioDeviceInfo.TYPE_LINE_ANALOG } -> AudioRoute.WIRED
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER in types -> AudioRoute.SPEAKER
            else -> AudioRoute.OTHER
        }
    }
}

/**
 * Asks other apps for silence while something is played, and passes on what they ask in return: speak more
 * quietly, pause, or stop. Pulled-out headphones count as "stop", so that nothing blares through a quiet bus.
 */
internal class AudioFocus(private val context: Context, private val manager: AudioManager) {
    interface Listener {
        fun onVolume(volume: Float)
        fun onPause()
        fun onResume()
        fun onStop()
    }

    private val mutableState = MutableStateFlow(FocusState.NONE)
    val state: StateFlow<FocusState> = mutableState.asStateFlow()

    suspend fun <T> hold(listener: Listener, block: suspend () -> T): T {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(SPEECH_ATTRIBUTES)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> { mutableState.value = FocusState.HELD; listener.onVolume(1f); listener.onResume() }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { mutableState.value = FocusState.DUCKED; listener.onVolume(DUCKED_VOLUME) }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { mutableState.value = FocusState.PAUSED; listener.onPause() }
                    AudioManager.AUDIOFOCUS_LOSS -> { mutableState.value = FocusState.LOST; listener.onStop() }
                }
            }
            .build()
        val unplugged = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = listener.onStop()
        }
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            mutableState.value = FocusState.LOST // a phone call, for example
            throw AudioBusyException()
        }
        mutableState.value = FocusState.HELD
        ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            return block()
        } finally {
            context.unregisterReceiver(unplugged)
            manager.abandonAudioFocusRequest(request)
            mutableState.value = FocusState.NONE
        }
    }

    private companion object {
        const val DUCKED_VOLUME = 0.25f
    }
}

/** Another app, such as a phone call, does not give up the sound. */
class AudioBusyException : Exception("another app is using the sound")

/** Plays samples while they are still being made. Android converts the voice's rate to that of the output. */
internal class PcmStream(private val sampleRate: Int) : AutoCloseable {
    private val track = AudioTrack.Builder()
        .setAudioAttributes(SPEECH_ATTRIBUTES)
        .setAudioFormat(format(sampleRate))
        .setTransferMode(AudioTrack.MODE_STREAM)
        // 250 ms. Android refuses a size that would cut a sample in two, as 22,050 bytes would.
        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT), sampleRate / 4 * Float.SIZE_BYTES))
        .build()
    private var written = 0L
    @Volatile private var paused = false

    init { track.play() }

    fun setVolume(volume: Float) { track.setVolume(volume) }
    fun pause() { paused = true; track.pause() }
    fun resume() { if (paused) { paused = false; track.play() } }

    /** Does not block a thread, so it can be cancelled at any time, also while paused. */
    suspend fun write(samples: FloatArray) {
        var offset = 0
        while (offset < samples.size) {
            val count = track.write(samples, offset, samples.size - offset, AudioTrack.WRITE_NON_BLOCKING)
            check(count >= 0) { "AudioTrack error $count" }
            offset += count
            written += count
            if (offset < samples.size) delay(15)
        }
    }

    /** Waits until the last sample has been heard. */
    suspend fun finish() {
        track.stop() // in streaming mode this still plays what is in the buffer
        var patience = (written - track.playbackHeadPosition).coerceAtLeast(0) * 1000 / sampleRate + 400
        var started = false
        while (patience > 0) {
            val heard = track.playbackHeadPosition
            if (heard >= written || (heard == 0 && started)) return // some phones set the counter back at the end
            if (heard > 0) started = true
            delay(20)
            if (!paused) patience -= 20
        }
    }

    override fun close() = track.release()
}

/** Short sounds that wait in memory, so that they start within a few milliseconds. */
internal class EffectPlayer(private val sampleRate: Int) {
    private val tracks = mutableMapOf<SoundEffect, AudioTrack>()

    @SuppressLint("Range")
    @Synchronized
    fun play(effect: SoundEffect, volume: Float = 1f) {
        val track = tracks.getOrPut(effect) { load(effect) }
        track.stop()
        track.reloadStaticData()
        track.setVolume(volume)
        track.play()
    }

    private fun load(effect: SoundEffect): AudioTrack {
        val samples = ToneSynth.render(effect, sampleRate)
        val track = AudioTrack.Builder()
            .setAudioAttributes(EFFECT_ATTRIBUTES)
            .setAudioFormat(format(sampleRate))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Float.SIZE_BYTES)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
        val written = track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        if (written != samples.size) {
            track.release()
            error("AudioTrack took $written of ${samples.size} samples")
        }
        return track
    }

    /** They are made again at the next use. */
    @Synchronized
    fun release() {
        tracks.values.forEach { it.release() }
        tracks.clear()
    }
}
