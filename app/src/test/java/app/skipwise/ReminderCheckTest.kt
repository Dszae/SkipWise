package app.skipwise

import android.app.Application
import android.app.NotificationManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class ReminderCheckTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private fun problem() = Reminders.problem(context)
    private fun due() = context.prefs().getLong("reminderDue", 0)

    @Test fun saysWhyRemindersMayNotArrive() = runBlocking {
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        notifications.setNotificationsEnabled(false)
        assertEquals(ReminderProblem.OFF, problem())
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Reminders.fix(context, problem()!!).action)

        notifications.setNotificationsEnabled(true)
        assertEquals(ReminderProblem.BATTERY, problem())
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Reminders.fix(context, problem()!!).action)
        Reminders.dismissProblem(context)
        assertEquals("asked once", null, problem())

        // A phone that has been on for an hour, with a class every day
        ShadowSystemClock.advanceBy(Duration.ofHours(1))
        val minute = 60_000L
        RoutineDb.get(context).dao().replaceSlots((1..7).map { Slot(subject = "Maths", day = it, start = 600, end = 660) })
        suspend fun openedAfter(late: Long): ReminderProblem? {
            context.prefs().edit { putLong("reminderDue", System.currentTimeMillis() - late) }
            Reminders.schedule(context)
            assertTrue("set again", due() > System.currentTimeMillis())
            return problem()
        }
        assertEquals("only just due", null, openedAfter(minute))
        assertEquals("the phone was off", null, openedAfter(SystemClock.elapsedRealtime() + minute))
        assertEquals(ReminderProblem.STOPPED, openedAfter(20 * minute))
        power.setIgnoringBatteryOptimizations(context.packageName, true)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Reminders.fix(context, problem()!!).action)
        Reminders.dismissProblem(context)
        assertEquals(null, problem())
    }
}

/** On its own, because the database doesn't outlive a test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class ReminderDayTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    /** Tuesday of the college's routine, one alarm after another as the phone runs them. */
    @Test fun aWholeDayOfReminders() = runBlocking {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val slots = Ics.parse(javaClass.getResource("/routine.ics")!!.readText())
        RoutineDb.get(context).dao().replaceSlots(slots)
        val manager = context.getSystemService(NotificationManager::class.java)
        val tuesday = slots.filter { it.day == 2 }
        for (slot in tuesday) {
            manager.cancelAll()
            val at = LocalDateTime.of(2026, 12, 29, 0, 0).plusMinutes(slot.start - 15L)
            Reminders.schedule(context, at.minusMinutes(1))
            assertEquals(at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), context.prefs().getLong("reminderDue", 0))
            Reminders.fire(context, at)
            assertTrue(manager.activeNotifications.any { it.notification.extras.getString("android.title") == "${slot.course} at ${slot.start.asTime()}" })
        }
        assertEquals(3, tuesday.size)
    }
}
