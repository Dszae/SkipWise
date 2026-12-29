package app.skipwise

import android.app.AlarmManager
import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

private val today = LocalDate.of(2026, 12, 28)
private val slots = Ics.parse(OfflineApp::class.java.getResource("/routine.ics")!!.readText())
private val friend = ShareCode.write(Student("राम \"R\"", slots, mapOf("Maths" to Tally(3, 4)), 75, today), withAttendance = true)
// More than one screenful, the longest running class an .ics can give, and awkward characters
private val backup = Backup(today, slots + Slot(subject = "गणित\n\"III\"", day = 7, start = 0, end = 1440, weeks = 500),
    List(400) { Mark("गणित\n\"III\"", today.toEpochDay() - it, 600, Status.entries[it % 3]) },
    listOf(Baseline("Maths", 0, 0), Baseline("Physics", 990, 1000)), 80, 45, "Asha", listOf(friend),
    listOf(Deadline(title = "Mid-term \"1\"", subject = "गणित", date = today.toEpochDay() + 9), Deadline(title = "Lab report", date = today.toEpochDay() + 2, exam = false, done = today.toEpochDay())),
    listOf(Lesson("गणित\n\"III\"", today.toEpochDay(), 600, "F = ma\nInertia: \"lazy\"", true)), listOf(Session(date = today.toEpochDay(), kind = Activity.EXAM_PREP, subject = "", minutes = 45)))

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupFileTest {
    @Test fun badFilesAreRefusedWhole() {
        val good = backup.write()
        assertEquals(backup, Backup.read(good))
        val from110 = org.json.JSONObject(good).apply { listOf("deadlines", "lessons", "sessions").forEach(::remove) }.toString()
        assertEquals(backup.copy(deadlines = emptyList(), lessons = emptyList(), sessions = emptyList()), Backup.read(from110))
        assertNull(Backup.read(""))
        assertNull(Backup.read("{}"))
        assertNull(Backup.read(good.dropLast(100)))
        assertNull(Backup.read(good.replace("\"skipwiseBackup\":1", "\"skipwiseBackup\":2")))
        assertNull(Backup.read(good.replaceFirst("SKIPPED", "MAYBE")))
        assertNull(Backup.read(good.replace("\"attended\":990", "\"attended\":1001")))
        assertNull(Backup.read(good.replace("\"end\":1440", "\"end\":-5")))
        assertNull(Backup.read(backup.copy(slots = emptyList()).write()))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1300dp-xhdpi", application = OfflineApp::class)
class BackupTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun Backup.withoutIds() = copy(slots = slots.map { it.copy(id = 0) }.sortedBy { it.toString() }, marks = marks.sortedBy { it.toString() },
        baselines = baselines.sortedBy { it.course }, deadlines = deadlines.map { it.copy(id = 0) }.sortedBy { it.date },
        sessions = sessions.map { it.copy(id = 0) })

    private fun waitFor(text: String) = ui.waitUntil(20_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun movesEverythingToAFreshInstallAndBack() {
        waitFor("Restore a backup")
        val vm = ViewModelProvider(ui.activity)[RoutineViewModel::class.java]
        val context = ui.activity.applicationContext
        val dao = RoutineDb.get(context).dao()
        val file = File(context.cacheDir, "backup.json").apply { writeText(backup.write()) }

        ui.runOnUiThread { vm.openBackup(Uri.fromFile(file)) }
        waitFor("Restore this backup?")
        ui.onNodeWithText("Restore").performClick()
        waitFor("Your backup is restored.")
        ui.onNodeWithText("OK").performClick()
        assertNotNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
        assertEquals(listOf("राम \"R\""), vm.friends.map { it.name })

        // Saving over a longer file leaves nothing of the old one behind
        file.appendText("x".repeat(1000))
        ui.runOnUiThread { vm.saveBackup(Uri.fromFile(file)) }
        waitFor("Your backup is saved. Keep a copy off this phone, such as in Google Drive or a message to yourself.")
        val again = Backup.read(file.readText())!!
        assertEquals(backup.withoutIds(), again.copy(saved = today).withoutIds())
        ui.onNodeWithText("OK").performClick()

        // Over existing attendance it warns, and Cancel changes nothing
        file.writeText(backup.copy(marks = backup.marks.take(1), baselines = emptyList(), friends = emptyList()).write())
        ui.runOnUiThread { vm.openBackup(Uri.fromFile(file)) }
        waitFor("Replace")
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(400, runBlocking { dao.marksNow() }.size)
        ui.runOnUiThread { vm.openBackup(Uri.fromFile(file)) }
        waitFor("Replace")
        ui.onNodeWithText("Replace").performClick()
        waitFor("Your backup is restored.")
        assertEquals(1, runBlocking { dao.marksNow() }.size)
        assertEquals(0, runBlocking { dao.baselinesNow() }.size)
        assertEquals(0, vm.friends.size)
        ui.onNodeWithText("OK").performClick()

        file.writeText("not a backup")
        ui.runOnUiThread { vm.openBackup(Uri.fromFile(file)) }
        waitFor("I couldn't read that file. It isn't a SkipWise backup, it's damaged, or a newer version made it.")
        assertEquals(1, runBlocking { dao.marksNow() }.size)
        ui.onNodeWithText("OK").performClick()

        ui.onNodeWithContentDescription("About SkipWise").performClick()
        ui.onNodeWithText("Save a backup").assertExists()
    }
}
