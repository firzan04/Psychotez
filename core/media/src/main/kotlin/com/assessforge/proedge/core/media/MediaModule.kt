package com.assessforge.proedge.core.media

import android.content.Context
import androidx.annotation.VisibleForTesting
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider

/** A computer has no camera and no microphone, so the tests of the screens put their own parts here. Empty in the app. */
@VisibleForTesting
object StandIns {
    var camera: StudioCamera? = null
    var ears: Ears? = null
    var microphone: Microphone? = null
    var check: TakeCheck? = null
    var track: SoundTrack? = null
    var space: FreeSpace? = null
    fun clear() { camera = null; ears = null; microphone = null; check = null; track = null; space = null }
}

@Module
@InstallIn(SingletonComponent::class)
internal object MediaModule {
    @Provides fun camera(real: Provider<CameraXStudio>): StudioCamera = StandIns.camera ?: real.get()
    @Provides fun ears(real: Provider<SherpaEars>): Ears = StandIns.ears ?: real.get()
    @Provides fun microphone(real: Provider<RealMicrophone>): Microphone = StandIns.microphone ?: real.get()
    @Provides fun takeCheck(): TakeCheck = StandIns.check ?: RealTakeCheck
    @Provides fun soundTrack(): SoundTrack = StandIns.track ?: RealSoundTrack
    @Provides fun freeSpace(@ApplicationContext context: Context): FreeSpace = StandIns.space ?: RealFreeSpace(context)
}
