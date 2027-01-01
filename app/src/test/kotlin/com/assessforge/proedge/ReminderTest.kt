package com.assessforge.proedge

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.assessforge.proedge.core.engine.Reminders
import id.psychotez.engine.Tier
import id.psychotez.engine.TrainingRule
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ReminderTest {
    @get:Rule val first = Prepared { Invented.install(it) }
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val reminders get() = first.parts.reminders()
    private val settings get() = first.parts.settings()
    private val engine get() = first.parts.engine()

    @Test fun theNextTimeOnThePhonesOwnClock() {
        val jakarta = ZoneId.of("Asia/Jakarta"); val berlin = ZoneId.of("Europe/Berlin"); fun hours(h: Long, m: Long = 0) = Duration.ofMinutes(h * 60 + m)
        assertEquals(hours(3), Reminders.untilNext(19 * 60, Instant.parse("2027-01-04T09:00:00Z"), jakarta))                  // 16:00 now
        assertEquals(hours(21), Reminders.untilNext(19 * 60, Instant.parse("2027-01-04T15:00:00Z"), jakarta))                 // 22:00 now
        assertEquals("not twice within a minute", hours(24), Reminders.untilNext(19 * 60, Instant.parse("2027-01-04T12:00:00Z"), jakarta))
        assertEquals("the night in which the clocks go forward has 23 hours", hours(23), Reminders.untilNext(0, Instant.parse("2027-03-27T23:00:00Z"), berlin))
    }

    @Test fun onlyWhenItHelps() = runBlocking {
        settings.reminder(null); engine.opened(); assertFalse("switched off", reminders.isWanted())
        settings.reminder(19 * 60); assertTrue(reminders.isWanted())
        val day = engine.day(); settings.opened(day.minusDays(4).toString()); assertTrue(reminders.isWanted()); settings.opened(day.minusDays(5).toString()); assertFalse("the app was not opened for five days", reminders.isWanted())
        engine.opened(); engine.saveRule(TrainingRule(tier = Tier.LIGHT, rest = setOf(day.dayOfWeek.value))); assertTrue("today is a rest day", engine.today.first().rest); assertFalse(reminders.isWanted())
    }

    @Test fun oneNotificationWithoutAnyDetail() {
        val manager = Shadows.shadowOf(context.getSystemService(NotificationManager::class.java)); reminders.show(); assertEquals("no permission", 0, manager.size())
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); reminders.show(); reminders.show(); assertEquals(1, manager.size())
        reminders.clear(); assertEquals(0, manager.size())
    }
}
