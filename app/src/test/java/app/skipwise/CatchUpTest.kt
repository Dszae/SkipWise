package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class CatchUpTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val friday = LocalDate.of(2026, 12, 11)
    private val maths = (1..5).map { Slot(subject = "Maths", day = it, start = 600, end = 660) }
    private fun mark(day: Int, status: Status) = Mark("Maths", LocalDate.of(2026, 12, day).toEpochDay(), 600, status)

    @Test fun findsOnlyClassesWithNoAnswer() {
        fun days(vararg marks: Mark, slots: List<Slot> = maths) =
            Routine(slots, marks.toList()).unmarked(friday).map { LocalDate.ofEpochDay(it.date).dayOfMonth }

        assertEquals("nothing before the first attendance", emptyList<Int>(), days())
        assertEquals("a cancelled class isn't attendance", emptyList<Int>(), days(mark(7, Status.CANCELLED)))
        assertEquals("not today, which has its own buttons", listOf(8, 10), days(mark(7, Status.WENT), mark(9, Status.CANCELLED)))
        assertEquals("a subject never marked stays quiet", listOf(8, 9, 10),
            days(mark(7, Status.SKIPPED), slots = maths + maths.map { it.copy(subject = "Physics", start = 700, end = 760) }))
        val old = Mark("Maths", friday.minusDays(60).toEpochDay(), 600, Status.WENT)
        assertEquals("two weeks back at most", friday.minusDays(14).toEpochDay(), Routine(maths, listOf(old)).unmarked(friday).first().date)
    }

    @Test fun goesFromDayToDayUntilAllAreMarked() {
        var routine by mutableStateOf(Routine(maths, listOf(mark(8, Status.WENT))))
        ui.setContent {
            SkipWiseTheme { Surface {
                TodayScreen(routine, friday.atTime(9, 0), { slots, date, status ->
                    routine = routine.copy(marks = routine.marks + slots.map { Mark(it.course, date.toEpochDay(), it.start, status!!) })
                }, null, nepali = false)
            } }
        }
        ui.onNodeWithText("2 classes on other days aren't marked, so they don't count yet").assertExists()
        System.getenv("SHOTS")?.let { folder ->
            ui.waitForIdle()
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "17-catch-up.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        ui.onNodeWithText("Mark").performClick()
        ui.onNodeWithText("9 December").assertExists()
        ui.onNodeWithText("Skipped").performClick()
        ui.onNodeWithText("1 class on another day isn't marked, so it doesn't count yet").assertExists()
        ui.onNodeWithText("Mark").performClick()
        ui.onNodeWithText("10 December").assertExists()
        ui.onNodeWithText("Went").performClick()
        ui.onNodeWithText("Mark").assertDoesNotExist()
        assertEquals(Tally(2, 3), routine.tally("Maths"))
    }
}
