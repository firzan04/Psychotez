package com.assessforge.proedge.core.assets

import android.media.MediaExtractor
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
internal object AssetsModule {
    @Provides
    @Singleton
    fun packInstaller(): PackInstaller = PackInstaller(
        client = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)) // the app may speak plain http, but only to a computer at home
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build(),
        verifier = PackManifestVerifier(::canPlay),
    )

    private fun canPlay(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            extractor.trackCount > 0
        } catch (_: IOException) {
            false
        } finally {
            extractor.release()
        }
    }
}
