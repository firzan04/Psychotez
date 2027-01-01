package com.assessforge.proedge

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Walks through a library of real books. It needs a folder with content.db and the kept files, named by PSYCHOTEZ_LIBRARY.
 * Such a folder never belongs in this repository, so the test is skipped everywhere else.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w393dp-h873dp-440dpi")
class RealLibraryTest {
    private val copy = object : ExternalResource() {
        override fun before() {
            val folder = System.getenv("PSYCHOTEZ_LIBRARY")
            assumeTrue("no real library here", folder != null)
            File(folder!!).copyRecursively(ApplicationProvider.getApplicationContext<Application>().noBackupFilesDir, overwrite = true)
        }
    }
    private val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val order: RuleChain = RuleChain.outerRule(copy).around(app)
    private val walk by lazy { Walker(app, "real-") }

    @Test
    fun library() = walk.through {
        tapButton("Lainnya"); tap("Buka perpustakaan")
        waitFor("Perlu dicek")
        picture("library")
        for ((group, name) in listOf("Kunci perlu dikonfirmasi" to "confirm", "Belum ada kunci" to "nokey", "Mungkin soal kembar" to "repeat", "Cek teksnya" to "text")) {
            if (!sees(group)) continue
            tap(group); waitFor("1 dari"); Thread.sleep(1500); picture("review-$name"); back(); waitFor("Perlu dicek")
        }
        tap("Penalaran: 51 keluarga"); waitFor("Latihan bagian ini"); picture("bank")
    }
}
