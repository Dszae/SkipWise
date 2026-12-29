package app.skipwise

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.TimeZone

class HolidayDatesTest {
    private fun days(vararg text: String) = text.flatMap { line ->
        val (first, last) = line.split("..").map(LocalDate::parse).let { it.first() to it.last() }
        generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }
    }.toSet()

    private fun year(bs: Int): List<LocalDate> {
        val first = NepaliDate.toAd(bs, 1, 1)!!
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it < NepaliDate.toAd(bs + 1, 1, 1)!! }.toList()
    }

    /** From the Home Ministry's notices, without Eid. */
    @Test fun matchesTheGovernmentLists() {
        assertEquals(days("2025-04-14", "2025-05-01", "2025-05-12", "2025-05-29", "2025-08-09", "2025-08-16", "2025-09-19", "2025-09-22",
            "2025-09-29..2025-10-04", "2025-10-20..2025-10-24", "2025-10-27", "2025-12-04", "2025-12-25", "2025-12-30", "2026-01-11",
            "2026-01-15", "2026-01-19", "2026-01-23", "2026-01-30", "2026-02-15", "2026-02-18", "2026-02-19", "2026-03-27"),
            year(2082).filter(PublicHolidays::countrywide).toSet())
        assertEquals(days("2026-04-14", "2026-05-01", "2026-05-29", "2026-08-28", "2026-09-04", "2026-09-19", "2026-10-11",
            "2026-10-17..2026-10-23", "2026-11-08..2026-11-12", "2026-11-15", "2026-12-24", "2026-12-25", "2026-12-30", "2027-01-11",
            "2027-01-15", "2027-01-30", "2027-02-07", "2027-02-11", "2027-02-19", "2027-03-06", "2027-03-09"),
            year(2083).filter(PublicHolidays::countrywide).toSet())
        assertEquals(mapOf("2026-08-29" to "Kathmandu Valley", "2026-09-14" to "women", "2026-09-25" to "Kathmandu Valley",
            "2027-03-21" to "hills and mountains", "2027-03-22" to "Terai", "2027-04-06" to "Kathmandu Valley"),
            year(2083).mapNotNull { date -> PublicHolidays.on(date)?.only?.let { "$date" to it } }.toMap())
        assertEquals("Buddha Jayanti", PublicHolidays.on(LocalDate.of(2025, 5, 12))!!.name)
    }

    @Test fun keepsWorkingInLaterYears() {
        for (bs in 2084..2140) {
            val names = year(bs).filter(PublicHolidays::countrywide).map { PublicHolidays.on(it)!!.name }
            assertTrue("$bs $names", names.count { "Dashain" in it } in 5..7 && names.count { "Tihar" in it } in 4..6)
            assertTrue("$bs has ${names.size}", names.size in 28..36)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", application = OfflineApp::class)
class PublicHolidaysTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val friday = LocalDate.of(2027, 1, 15) // Maghe Sankranti
    private val slots = (1..5).map { Slot(subject = "Maths", day = it, start = 600, end = 660) }

    @Test fun cancelsOnceAndLeavesTheUsersChoices() = runBlocking {
        val dao = RoutineDb.get(context).dao()
        fun mark(date: LocalDate, status: Status) = Mark("Maths", date.toEpochDay(), 600, status)
        suspend fun on(date: LocalDate) = dao.marksNow().find { it.date == date.toEpochDay() }?.status
        val from = friday.minusDays(7).atTime(12, 0)
        dao.replaceSlots(slots)

        Reminders.schedule(context, from)
        assertEquals("only in Nepal", 0, dao.marksNow().size)

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kathmandu"))
        val went = LocalDate.of(2027, 1, 11)
        dao.mark(listOf(mark(went, Status.WENT)))
        Reminders.schedule(context, from)
        assertEquals("already answered", Status.WENT, on(went))
        assertEquals(Status.CANCELLED, on(friday))
        assertEquals("Holi depends on the district", null, on(LocalDate.of(2027, 3, 22)))

        dao.unmark(listOf(mark(friday, Status.CANCELLED)))
        Reminders.schedule(context, from)
        assertEquals("put back by the user", null, on(friday))

        dao.replaceSlots(slots + Slot(subject = "Physics", day = 5, start = 700, end = 760))
        Reminders.schedule(context, from)
        assertEquals("a class added later", listOf("Physics"), dao.marksNow().filter { it.date == friday.toEpochDay() }.map { it.course })

        val holidays = listOf(LocalDate.of(2026, 12, 25), friday, LocalDate.of(2027, 2, 19)).map { mark(it, Status.CANCELLED) }
        assertEquals("a holiday says nothing about the class", null, cancelWarning(slots[4], holidays, LocalDate.of(2027, 2, 26)))

        PublicHolidays.startOver(context)
        Reminders.schedule(context, from)
        assertEquals("after a restore", Status.CANCELLED, on(friday))
    }

    @Test fun todayNamesTheHoliday() {
        ui.setContent {
            SkipWiseTheme { Surface {
                TodayScreen(Routine(slots, listOf(Mark("Maths", friday.toEpochDay(), 600, Status.CANCELLED))),
                    friday.atTime(8, 0), { _, _, _ -> }, null, nepali = true)
            } }
        }
        ui.onNodeWithText("Maghe Sankranti, public holiday").assertExists()
        ui.onNodeWithText("Cancelled for the holiday. If your college has class, tap Cancelled to put it back.").assertExists()
        System.getenv("SHOTS")?.let { folder ->
            ui.waitForIdle()
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "18-public-holiday.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
