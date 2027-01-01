package com.assessforge.proedge

import id.psychotez.backup.Manifest
import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.backup.Held
import id.psychotez.access.Access
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The pages about the app itself: how it looks, what it keeps and what leaves the phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class SettingsScreensTest {
    @get:Rule(order = 0) val first = Prepared { tenDays(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "x-") { test.methodName } }; private val parts get() = first.parts
    private fun left(text: String) = app.onAllNodes(hasContentDescription(text) and hasClickAction()).onFirst().fetchSemanticsNode().positionInRoot.x
    private fun file(name: String) = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, name)

    @Test fun access() = walk.through {
        tapButton("More"); waitFor("Access and display"); picture("more"); tapButton("Change the display"); waitFor("This is how it looks"); picture("access"); val right = left("Delete the last digit")
        tap("Left-handed"); until("the other side") { runBlocking { parts.settings().now() }.access.leftHanded }; waitFor("This is how it looks"); assertTrue("the side keys moved", left("Delete the last digit") < right)
        tap("Easier reading"); until("another typeface") { runBlocking { parts.settings().now() }.access.easyReading }; tap("Calm mode"); tap("Focus mode in every session"); waitFor("This is how it looks"); picture("access-easy"); waitFor("More time"); tapButton("1.5×"); waitFor("A Check always uses"); picture("access-time")
        until("kept") { runBlocking { parts.settings().now() }.access == Access(easyReading = true, calm = true, focus = true, leftHanded = true, moreTime = 1.5) }
        back(); tapButton("Practise"); tap("Turned shapes"); waitFor("never compared"); app.onAllNodes(hasText("1.5×") and isSelected()).onFirst().assertExists(); picture("more-time-brief")
    }

    @Test fun backup() = walk.through {
        tapButton("More"); tapButton("Backup file"); waitFor("Save a backup file"); picture("backup"); val to = file("backup.zip"); to.createNewFile()
        parts.backupDesk().save(Uri.fromFile(to), Manifest.Includes()); waitFor("The file is saved"); picture("backup-saved"); tapButton("Got it"); assertFalse(sees("The file is saved")); waitFor("Last")
        parts.backupDesk().restore(Uri.fromFile(to)); waitFor("Your backup is in"); picture("backup-back"); tapButton("Got it")
        to.writeBytes(to.readBytes().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }); parts.backupDesk().restore(Uri.fromFile(to)); waitFor("damaged"); picture("backup-damaged")
    }

    @Test fun deleting() = walk.through {
        tapButton("More"); tapButton("What is stored, and deleting"); waitFor("Practice history"); picture("data"); app.onAllNodes(hasContentDescription("Delete: Practice history")).onFirst().performScrollTo().performClick(); waitFor("Save a backup file first"); picture("data-ask")
        tapButton("Yes, delete"); waitFor("Deleted"); picture("data-gone"); runBlocking { assertEquals(0, parts.holdings().look().first { it.what == Held.PRACTICE }.count); assertEquals(0, parts.engine().today.first().streak.current) }
        waitFor("Everything"); picture("data-end"); back(); tapButton("Today"); waitFor("Today's plan"); picture("data-today")
    }

    @Test fun privacyAndLicences() = walk.through {
        tapButton("More"); tapButton("Privacy"); waitFor("Answers"); picture("privacy"); waitFor("Google account"); picture("privacy-end"); back()
        tapButton("About this app and licences"); waitFor("AssessForge Pro Edge"); picture("about"); waitFor("llama.cpp"); picture("about-parts"); app.onAllNodes(hasText("Read the GPL-3.0") and hasClickAction()).onFirst().performScrollTo().performClick(); waitFor("GNU GENERAL PUBLIC LICENSE"); picture("licence")
    }

    @Test fun aResultAsFiles() = walk.through { tapButton("Results"); tap("All practice, tests and Checks"); tap("Made test · test 2"); tapButton("Save as file"); waitFor("This test as files"); waitFor("Choose a folder and save"); picture("files") }
}

/** What the first page says once. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class NewsTest {
    @get:Rule(order = 0) val first = Prepared { it.settings().historyBack(true); ApplicationProvider.getApplicationContext<Application>().noBackupFilesDir.resolve("crash.txt").writeText("Time: now\njava.lang.IllegalStateException\n  at com.assessforge.proedge.Made.up(Made.kt:12)") }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "x-") { test.methodName } }

    @Test fun oneAfterTheOther() = walk.through {
        waitFor("The app stopped last time"); picture("news-crash"); tapButton("Look at the error"); tapButton("Show the text"); waitFor("IllegalStateException"); picture("crash"); tapButton("Delete"); until("gone") { !sees("IllegalStateException") }; back()
        waitFor("Your history is back"); picture("news-back"); tapButton("Not now"); until("said once") { !sees("Your history is back") }; assertNull(runBlocking { first.parts.arrivals().news() })
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h780dp-night-xhdpi", fontScale = 2f)
class SettingsLargeTest {
    @get:Rule(order = 0) val first = Prepared { it.settings().access { Access(easyReading = true, leftHanded = true) } }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "xl-") { test.methodName } }

    @Test fun access() = walk.through { tapButton("Lainnya"); waitFor("Tampilan dan akses"); picture("more"); tapButton("Atur tampilan"); waitFor("Kayak gini tampilannya"); picture("access"); waitFor("Kidal"); picture("access-hands"); waitFor("Waktu tambahan"); picture("access-time") }
    @Test fun data() = walk.through { tapButton("Lainnya"); tapButton("File cadangan"); waitFor("PDF"); picture("backup"); back(); tapButton("Yang tersimpan, dan cara hapusnya"); picture("data"); back(); tapButton("Privasi"); picture("privacy"); back(); tapButton("Tentang aplikasi dan lisensi"); picture("about") }
}
