package com.assessforge.proedge.core.audio

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Layer 3: sound files and the sound of videos. Media3 pauses, ducks and reacts to unplugged headphones by itself. */
@OptIn(UnstableApi::class) // choosing the decoders is not yet a stable part of Media3
internal class ClipPlayer(private val context: Context) {
    /**
     * Returns when the file has ended, or earlier when the headphones are pulled out. Cancelling stops it.
     *
     * @throws AudioBusyException when another app, such as a phone call, keeps the sound. Media3 itself would wait forever.
     */
    suspend fun play(uri: Uri) = withContext(Dispatchers.Main) {
        val ended = CompletableDeferred<Unit>()
        // If the phone's own decoder fails, Media3 tries the next one instead of staying silent.
        val player = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        try {
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) ended.complete(Unit) }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (playWhenReady) return
                    when (reason) {
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> ended.completeExceptionally(AudioBusyException())
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> ended.complete(Unit)
                    }
                }
                override fun onPlayerError(error: PlaybackException) { ended.completeExceptionally(error) }
            })
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.play()
            ended.await()
        } finally {
            player.release()
        }
    }
}
