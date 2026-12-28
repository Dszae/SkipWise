package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class HolidayTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun cancelsARangeAndPutsItBack() {
        val monday = LocalDate.of(2026, 12, 7)
        val slots = (1..5).map { Slot(subject = "Maths", day = it, start = 600, end = 660) }
        val went = Mark("Maths", monday.toEpochDay() + 1, 600, Status.WENT)
        var routine by mutableStateOf(Routine(slots, listOf(went)))
        ui.setContent {
            SkipWiseTheme { Surface {
                TodayScreen(routine, LocalDateTime.of(2026, 12, 7, 9, 0), { _, _, _ -> }, null, onHoliday = { marks, keep ->
                    routine = routine.copy(marks = if (keep) routine.marks + marks else routine.marks - marks.toSet())
                })
            } }
        }
        fun open() {
            ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Holiday of several days"))
            ui.onNodeWithText("Holiday of several days").performClick()
        }
        fun tap(day: String) = ui.onNodeWithText(day, substring = true).performScrollTo().performClick()

        open()
        ui.onNodeWithText("Cancel classes").assertIsNotEnabled()
        tap("December 7, 2026")
        ui.onNodeWithText("Now tap the last day off").assertExists()
        tap("December 18, 2026")
        System.getenv("SHOTS")?.let { folder ->
            ui.waitForIdle()
            val view = ShadowDialog.getLatestDialog().window!!.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "14-holiday.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Ten weekdays, and the one that was attended stays
        ui.onNodeWithText("Cancel 9 classes").performClick()
        assertEquals(9, routine.marks.count { it.status == Status.CANCELLED })
        assertEquals(1, routine.marks.count { it == went })

        open()
        tap("December 14, 2026")
        tap("December 18, 2026")
        ui.onNodeWithText("Put 5 classes back").performClick()
        assertEquals(4, routine.marks.count { it.status == Status.CANCELLED })
    }
}
