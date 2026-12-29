package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.app.NotificationManager
import android.app.AlarmManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/** Has already checked for updates today, so tests stay off the network. Outside Nepal, so its holidays don't depend on today's date. */
open class OfflineApp : android.app.Application() {
    override fun onCreate() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        super.onCreate()
        prefs().edit().putLong("checked", System.currentTimeMillis()).commit()
    }
}

/** Drives the real app with the college's file. Set SHOTS to a folder to save screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", application = OfflineApp::class)
class AppTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        val folder = System.getenv("SHOTS") ?: return
        ui.waitForIdle()
        ui.activity.window.decorView.let { view ->
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun waitFor(text: String) = ui.waitUntil(10_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun importMarkAndRemind() {
        waitFor("Import .ics file")
        shot("1-welcome")

        val uri = Uri.parse("content://test/routine.ics")
        shadowOf(ui.activity.contentResolver).registerInputStream(uri, javaClass.getResourceAsStream("/routine.ics"))
        val vm = androidx.lifecycle.ViewModelProvider(ui.activity)[RoutineViewModel::class.java]
        ui.runOnUiThread { vm.importIcs(uri) }
        waitFor("Check your routine")
        shot("2-review")
        ui.onNodeWithText("Save routine").performClick()
        waitFor("Attendance")
        shot("3-today")

        ui.onNodeWithText("Attendance").performClick()
        waitFor("College minimum")
        // Robolectric never goes idle with a text field inside any dialog, so this skips the dialog
        ui.runOnUiThread { vm.setBaseline(Baseline("Communication English", 8, 10)) }
        waitFor("Went to 8 of 10. Skip this and you're at 72%.")
        assertEquals(1, vm.routine.value!!.baselines.size)
        shot("4-attendance")

        ui.onNodeWithText("Routine").performClick()
        waitFor("17 classes a week")
        shot("5-routine")
        ui.onNodeWithText("Today").performClick()
        ui.onNodeWithContentDescription("About SkipWise").performClick()
        ui.onNodeWithText("Dipesh Sapkota").assertExists()
        shot("11-about")
        ui.onNodeWithText("What's new").performScrollTo().performClick()
        ui.onNodeWithText("1.12").assertExists()
        shot("12-news")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Report a problem").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Your report").performTextInput("Tapped Went & it closed")
        shot("13-report")
        ui.onNodeWithText("Send report").assertIsEnabled()
        ui.onNodeWithText("Your email, if you'd like a reply").performTextInput("not an address")
        ui.onNodeWithText("Send report").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Back").performClick()

        // A reminder fires, then the notification's own button records the class
        val context = ui.activity.applicationContext
        shadowOf(ui.activity.application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertNotNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
        val dao = RoutineDb.get(context).dao()
        runBlocking { Reminders.fire(context, LocalDateTime.of(2026, 12, 28, 13, 45)) }
        val manager = context.getSystemService(NotificationManager::class.java)
        val asked = manager.activeNotifications.single().notification
        assertEquals("Did you go to Engineering Mathematics III?", asked.extras.getString("android.title"))
        assertEquals(listOf("Went", "Skipped", "Cancelled"), asked.actions.map { it.title })
        asked.actions[1].actionIntent.send()
        shadowOf(android.os.Looper.getMainLooper()).idle() // delivers the broadcast
        ui.waitUntil(10_000) { runBlocking { dao.marksNow() }.isNotEmpty() }
        assertEquals(Mark("Engineering Mathematics III", LocalDate.of(2026, 12, 28).toEpochDay(), 780, Status.SKIPPED),
            runBlocking { dao.marksNow() }.single())
    }
}

/** The Today screen on a fixed Monday. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1300dp-xhdpi")
class TodayTest {
    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test @Config(sdk = [34], qualifiers = "w360dp-h1300dp-night-xhdpi") fun smallDarkPhone() = showsVerdictsAndMarks()

    @Test fun showsVerdictsAndMarks() {
        val slots = Ics.parse(javaClass.getResource("/routine.ics")!!.readText())
        val monday = LocalDate.of(2026, 12, 28)
        val marked = mutableListOf<Pair<String, Status?>>()
        val shotFor = mutableListOf<String>()
        ui.setContent {
            SkipWiseTheme {
                androidx.compose.material3.Surface {
                    TodayScreen(
                        Routine(slots, listOf(Mark("Computer Graphics and Visualization (Practical)", monday.toEpochDay(), 555, Status.WENT)),
                            listOf(Baseline("Theory of Computation", 28, 32), Baseline("Engineering Mathematics III", 14, 18)) ).let { r ->
                                r.copy(marks = r.marks + (1L..9L).map { Mark("Theory of Computation", monday.toEpochDay() - it, 690, if (it in listOf(3L, 7L)) Status.SKIPPED else if (it == 5L) Status.CANCELLED else Status.WENT) },
                                    baselines = r.baselines + Baseline("Communication English", 19, 20))
                            },
                        LocalDateTime.of(2026, 12, 28, 11, 45),
                        { s, _, status -> marked += s[0].course to status }, { shotFor += it },
                        update = { UpdateBanner("1.5", null) {} },
                    )
                }
            }
        }
        ui.onNodeWithText("Board photo for Theory of Computation").performClick()
        ui.onNodeWithText("Change").performClick()
        ui.onAllNodesWithText("Microprocessors").onLast().performScrollTo().performClick()
        ui.onNodeWithText("Board photo for Microprocessors").performClick() // stays chosen
        assertEquals(listOf("Theory of Computation", "Microprocessors", "Microprocessors"), shotFor)
        ui.onNodeWithText("skips left").assertExists()
        ui.onNodeWithText("5").assertExists()
        ui.onNodeWithContentDescription("Go. Skip this and you're at 73%.").assertExists()
        // The class that's on comes first, then the finished one. Later ones can only be cancelled
        ui.onAllNodesWithText("Went").assertCountEquals(2)
        ui.onAllNodesWithText("Went")[1].assertIsSelected().performClick()
        ui.onAllNodesWithText("Skipped")[0].performClick()
        ui.onNodeWithText("Engineering Mathematics III").performClick()
        ui.onNodeWithText("Mark as cancelled").performClick()
        assertEquals(listOf("Computer Graphics and Visualization (Practical)" to null, "Theory of Computation" to Status.SKIPPED,
            "Engineering Mathematics III" to Status.CANCELLED), marked)
        System.getenv("SHOTS")?.let { folder ->
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "6-monday${if (ui.activity.resources.configuration.screenWidthDp < 400) "-small-dark" else ""}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
