package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.app.NotificationManager
import android.app.AlarmManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

/** Drives the real app with the college's file. Set SHOTS to a folder to save screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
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
        waitFor("Add earlier attendance")
        // Robolectric never goes idle with a text field inside any dialog, so this skips the dialog
        ui.runOnUiThread { vm.setBaseline(Baseline("Communication English", 8, 10)) }
        waitFor("80%, went to 8 of 10")
        assertEquals(1, vm.routine.value!!.baselines.size)
        shot("4-attendance")

        ui.onNodeWithText("Routine").performClick()
        shot("5-routine")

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
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class TodayTest {
    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()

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
                            listOf(Baseline("Theory of Computation", 34, 40), Baseline("Engineering Mathematics III", 14, 18))),
                        LocalDateTime.of(2026, 12, 28, 11, 45),
                        { s, _, status -> marked += s[0].course to status }, { shotFor += it },
                    )
                }
            }
        }
        ui.onNodeWithText("Board photo for Theory of Computation").performClick()
        assertEquals(listOf("Theory of Computation"), shotFor)
        ui.onNodeWithText("You can skip 5 more.").assertExists()
        ui.onNodeWithText("Go. Skip this and you're at 73%.").assertExists()
        ui.onAllNodesWithText("Went")[0].assertIsSelected().performClick()
        ui.onAllNodesWithText("Skipped")[1].performClick()
        ui.onAllNodesWithText("Went")[2].assertIsNotEnabled()
        assertEquals(listOf("Computer Graphics and Visualization (Practical)" to null, "Theory of Computation" to Status.SKIPPED), marked)
        System.getenv("SHOTS")?.let { folder ->
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "6-monday.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
