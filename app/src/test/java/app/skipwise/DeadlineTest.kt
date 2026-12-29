package app.skipwise

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private val today = LocalDate.of(2026, 12, 28)
private val exam = Deadline(title = "Mid-term", subject = "Maths", date = today.toEpochDay() + 2)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class UpgradeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The tables exactly as 1.11 made them. */
    @Test fun attendanceSurvivesTheUpgrade() {
        val file = context.getDatabasePath("routine.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (sql in listOf(
                "CREATE TABLE `slots` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subject` TEXT NOT NULL, `practical` INTEGER NOT NULL, `teacher` TEXT NOT NULL, `room` TEXT NOT NULL, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `firstDay` INTEGER NOT NULL, `weeks` INTEGER NOT NULL)",
                "CREATE TABLE `marks` (`course` TEXT NOT NULL, `date` INTEGER NOT NULL, `start` INTEGER NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`course`, `date`, `start`))",
                "CREATE TABLE `baselines` (`course` TEXT NOT NULL, `attended` INTEGER NOT NULL, `held` INTEGER NOT NULL, PRIMARY KEY(`course`))",
                "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
                "INSERT INTO room_master_table VALUES(42, '98bbc5ab0fb4b26780b047f6d6ba3833')",
                "INSERT INTO slots VALUES(7, 'Maths', 0, 'T', 'R', 1, 600, 660, 0, 0)",
                "INSERT INTO marks VALUES('Maths', 20000, 600, 'SKIPPED')",
                "INSERT INTO baselines VALUES('Maths', 17, 20)",
            )) db.execSQL(sql)
            db.version = 1
        }
        val dao = RoutineDb.get(context).dao()
        runBlocking {
            assertEquals(listOf(Slot(7, "Maths", false, "T", "R", 1, 600, 660)), dao.slotsNow())
            assertEquals(listOf(Mark("Maths", 20000, 600, Status.SKIPPED)), dao.marksNow())
            assertEquals(listOf(Baseline("Maths", 17, 20)), dao.baselinesNow())
            assertEquals(emptyList<Deadline>(), dao.deadlinesNow())
            dao.setDeadlines(listOf(exam))
            assertEquals(listOf(exam), dao.deadlinesNow().map { it.copy(id = 0) })
            dao.setLessons(listOf(Lesson("Maths", 20000, 600, "Limits")))
            dao.setSessions(listOf(Session(1, 20000, Activity.STUDY, "Maths", 30)))
            assertEquals("Limits", dao.lessonsNow().single().notes)
            assertEquals(30, dao.sessionsNow().single().minutes)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class UpgradeFrom113Test {
    /** The tables as 1.12 and 1.13 made them. */
    @Test fun deadlinesSurviveTheUpgrade() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("routine.db").apply { parentFile!!.mkdirs() }, null).use { db ->
            for (sql in listOf(
                "CREATE TABLE `slots` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subject` TEXT NOT NULL, `practical` INTEGER NOT NULL, `teacher` TEXT NOT NULL, `room` TEXT NOT NULL, `day` INTEGER NOT NULL, `start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `firstDay` INTEGER NOT NULL, `weeks` INTEGER NOT NULL)",
                "CREATE TABLE `marks` (`course` TEXT NOT NULL, `date` INTEGER NOT NULL, `start` INTEGER NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`course`, `date`, `start`))",
                "CREATE TABLE `baselines` (`course` TEXT NOT NULL, `attended` INTEGER NOT NULL, `held` INTEGER NOT NULL, PRIMARY KEY(`course`))",
                "CREATE TABLE `deadlines` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `date` INTEGER NOT NULL, `exam` INTEGER NOT NULL)",
                "INSERT INTO marks VALUES('Maths', 20000, 600, 'WENT')",
                "INSERT INTO deadlines VALUES(4, 'Lab report', 'Physics', 20500, 0)",
            )) db.execSQL(sql)
            db.version = 2
        }
        val dao = RoutineDb.get(context).dao()
        runBlocking {
            assertEquals(listOf(Deadline(4, "Lab report", "Physics", 20500, exam = false, done = 0)), dao.deadlinesNow())
            assertEquals(listOf(Mark("Maths", 20000, 600, Status.WENT)), dao.marksNow())
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class DeadlineReminderTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test fun remindsTheEveningBeforeAndThatMorning() = runBlocking {
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val manager = context.getSystemService(NotificationManager::class.java)
        fun next() = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(alarms.scheduledAlarms.single().triggerAtMs), ZoneId.systemDefault())
        fun shown() = manager.activeNotifications.single().notification.extras.run { getString("android.title") to getString("android.text") }
        val dao = RoutineDb.get(context).dao()
        dao.setDeadlines(listOf(exam))

        // Works without a routine, and between classes
        Reminders.schedule(context, today.atTime(12, 0))
        val evening = today.plusDays(1).atTime(18, 0)
        assertEquals(evening, next())
        Reminders.fire(context, evening)
        assertEquals("Exam tomorrow" to "Mid-term, Maths", shown())
        val morning = today.plusDays(2).atTime(7, 0)
        assertEquals(morning, next())
        dao.replaceSlots(listOf(Slot(subject = "Maths", day = 3, start = 400, end = 460)))
        Reminders.schedule(context, evening)
        assertEquals(today.plusDays(2).atTime(6, 25), next()) // the class comes first
        Reminders.fire(context, next())
        assertEquals(morning, next())
        manager.cancelAll()
        Reminders.fire(context, morning)
        assertEquals("Exam today" to "Mid-term, Maths", shown())
    }

    @Test fun examDaysAreNeverSuggested() {
        val slots = (1..5).map { Slot(subject = "Maths", day = it, start = 600, end = 660) }
        val routine = Routine(slots, baselines = listOf(Baseline("Maths", 100, 100)))
        val friday = today.plusDays(4)
        assertEquals(friday, findHolidays(routine.student("", today), today).first().date)
        val busy = routine.copy(deadlines = listOf(Deadline(title = "Final", date = friday.toEpochDay()))).student("", today)
        assertFalse(busy.canSkip(friday))
        assertFalse(findHolidays(busy, today).any { it.date == friday })
        assertTrue(routine.copy(deadlines = listOf(Deadline(title = "Essay", date = friday.toEpochDay(), exam = false))).student("", today).canSkip(friday))
        // An exam on a Saturday isn't a day off either
        val saturday = routine.copy(deadlines = listOf(Deadline(title = "Final", date = friday.toEpochDay() + 1))).student("", today)
        assertEquals(1, findHolidays(saturday, today).find { it.date == friday }?.daysOff ?: 1)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1000dp-xhdpi")
class DeadlineScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) = System.getenv("SHOTS")?.let { folder ->
        ui.waitForIdle()
        val view = ui.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun addsAndCountsDown() {
        var saved by mutableStateOf<Deadline?>(null)
        ui.setContent {
            SkipWiseTheme { Surface {
                val slots = listOf(Slot(subject = "Maths", day = 1, start = 600, end = 660))
                if (saved == null) DeadlineScreen(Deadline(title = "", date = 0), listOf("Maths"), today, true, {}, { saved = it }, {})
                else TodayScreen(Routine(slots, deadlines = listOf(saved!!, Deadline(5, "Old", date = 3), Deadline(6, "Lab report", date = today.toEpochDay() + 1, exam = false))),
                    today.atTime(9, 0), { _, _, _ -> }, null, nepali = true)
            } }
        }
        ui.onNodeWithText("Name, like Mid-term").performTextInput(" Mid-term ")
        ui.onNodeWithText("Save").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithContentDescription(", 27 December 2026", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("That day has passed").assertExists()
        ui.onNodeWithText("Save").assertIsNotEnabled()
        ui.onNodeWithText("Choose a subject").performScrollTo().performClick()
        ui.onNodeWithText("Maths").performClick()
        ui.onNodeWithContentDescription(", 9 January 2027", substring = true).performScrollTo().performClick()
        shot("18-deadline")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(Deadline(0, "Mid-term", "Maths", today.toEpochDay() + 12, true), saved)
        ui.onNodeWithText("In 12 days").assertExists()
        ui.onNodeWithText("Exam, Maths, 25 Poush").assertExists()
        ui.onNodeWithText("Tomorrow").assertExists()
        ui.onNodeWithText("Old").assertDoesNotExist()
        shot("19-countdown")
    }
}
