package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

private val sunday = LocalDate.of(2026, 12, 27)
private val slots = Ics.parse(PlanLogicTest::class.java.getResource("/routine.ics")!!.readText())
private val courses = slots.map { it.course }.distinct()

private fun student(name: String, attended: Int, held: Int, vararg except: Pair<String, Tally>) =
    Student(name, slots, courses.associateWith { Tally(attended, held) } + except, 75, sunday)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanLogicTest {
    init { java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) } // no Nepali holidays among the made-up dates
    @Test fun findsLongWeekendsFirst() {
        val best = findHolidays(student("You", 17, 20), sunday)
        assertEquals(LocalDate.of(2027, 1, 1), best[0].date) // Friday, with a free Saturday and Sunday
        assertEquals(3, best[0].daysOff)
        assertEquals(listOf("Computer Graphics and Visualization", "Microprocessors"), best[0].missed.map { it.course })
        assertEquals(3, best.map { it.date.dayOfWeek }.distinct().size)
    }

    @Test fun neverSuggestsADayThatBreaksTheLimit() {
        for (attended in 10..20) {
            val me = student("You", attended, 20)
            for (h in findHolidays(me, sunday)) {
                val totals = courses.associateWith { intArrayOf(attended, 20) }
                var d = sunday.plusDays(1)
                while (d <= h.date) {
                    for (s in slots.filter { it.isOn(d) }) totals.getValue(s.course).let { it[1]++; if (d != h.date) it[0]++ }
                    d = d.plusDays(1)
                }
                assertTrue("$attended ${h.date}", h.missed.all { m -> totals.getValue(m.course).let { it[0] * 100 >= 75 * it[1] } })
            }
        }
        assertEquals(emptyList<Holiday>(), findHolidays(student("You", 0, 60), sunday))
    }

    @Test fun missingAttendanceIsNotGuessed() {
        val me = student("You", 20, 20, "Microprocessors" to Tally(0, 0))
        assertEquals(listOf("Microprocessors"), me.unknown)
        assertTrue(findHolidays(me, sunday).none { h -> h.missed.any { it.course == "Microprocessors" } })
    }

    @Test fun gangDaysNameWhoIsStuck() {
        val fine = student("Asha", 20, 20)
        assertEquals(emptyList<String>(), findGangDays(listOf(fine, student("You", 20, 20)), sunday)[0].stuck)
        assertEquals(listOf("Ram"), findGangDays(listOf(fine, student("Ram", 1, 40)), sunday)[0].stuck)
    }

    @Test fun travelWarningOnlyOnBadDays() {
        val friday = LocalDate.of(2027, 1, 1) // 180 minutes of class
        assertNull(worthGoing(student("You", 20, 20), friday, 85))
        assertNull(worthGoing(student("You", 20, 20), friday, 0))
        assertEquals("180 minutes of travel for 180 minutes of class, and you can afford to skip it.",
            worthGoing(student("You", 20, 20), friday, 90))
        assertTrue(worthGoing(student("You", 1, 40), friday, 90)!!.endsWith("but you can't afford to skip it."))
        assertNull(worthGoing(student("You", 20, 20), sunday, 90))
    }

    @Test fun radarIgnoresHolidays() {
        val slot = slots.first { it.day == 5 }
        val other = slots.last { it.day == 5 }
        val fridays = List(6) { LocalDate.of(2026, 12, 25).minusWeeks(it.toLong()).toEpochDay() }
        fun marks(cancelled: Int, otherStatus: Status) = fridays.flatMapIndexed { i, d -> listOf(
            Mark(slot.course, d, slot.start, if (i < cancelled) Status.CANCELLED else Status.WENT), Mark(other.course, d, other.start, otherStatus)) }
        assertEquals("Cancelled 4 of the last 6 Fridays. Check before you leave home.", cancelWarning(slot, marks(4, Status.WENT), sunday))
        assertNull(cancelWarning(slot, marks(2, Status.WENT), sunday))
        assertNull(cancelWarning(slot, marks(4, Status.CANCELLED), sunday))
    }

    @Test fun longHolidays() {
        val routine = Routine(slots)
        val days = (0L..20L).map(sunday::plusDays)
        val marks = routine.classesBetween(sunday, sunday.plusDays(20))
        assertEquals(days.sumOf { d -> slots.count { it.isOn(d) } }, marks.size)
        assertEquals(emptyList<Mark>(), routine.classesBetween(sunday, sunday.minusDays(1)))
        assertEquals(emptyList<Slot>(), days.flatMap(routine.copy(marks = marks).student("", sunday.minusDays(1))::classesOn))

        // Three weeks off say nothing about a class that has its day to itself. The same class called off alone does
        val alone = Slot(subject = "Physics", day = 3, start = 600, end = 660)
        val daily = (1..5).filter { it != 3 }.map { Slot(subject = "Maths", day = it, start = 600, end = 660) }
        val off = Routine(daily + alone).classesBetween(sunday, sunday.plusDays(20))
        assertNull(cancelWarning(alone, off, sunday.plusDays(21)))
        assertEquals("Cancelled 3 of the last 3 Wednesdays. Check before you leave home.",
            cancelWarning(alone, off.filter { it.course == "Physics" }, sunday.plusDays(21)))
    }

    @Test fun codesSurviveTheTripAndRejectJunk() {
        val me = student("Asha\tK", 17, 20)
        val friend = ShareCode.read(ShareCode.write(me, withAttendance = true))!!
        assertEquals("Asha K", friend.name)
        assertEquals(me.tallies, friend.tallies)
        assertEquals(findHolidays(me, sunday).map { it.date }, findHolidays(friend, sunday).map { it.date })
        val shared = ShareCode.read(ShareCode.write(me, withAttendance = false))!!
        assertEquals(slots, shared.slots)
        assertEquals("" to emptyMap<String, Tally>(), shared.name to shared.tallies)
        for (junk in listOf("", "https://example.com", "SKIPWISE1:", "SKIPWISE1:!!!", "SKIPWISE1:AAAA")) assertNull(ShareCode.read(junk))
        val bad = me.copy(slots = listOf(slots[0].copy(day = 9)))
        assertNull(ShareCode.read(ShareCode.write(bad, true)))
        assertNull(ShareCode.read(ShareCode.write(me.copy(tallies = mapOf("A" to Tally(9, 3))), true)))
        assertNull(ShareCode.read(ShareCode.write(me.copy(slots = List(2000) { slots[0].copy(subject = "x".repeat(100)) }), true)))
    }

    @Test fun weekReportCountsSevenDays() {
        val lab = slots.first { it.day == 1 } // 135 minutes
        val monday = LocalDate.of(2026, 12, 21).toEpochDay()
        val r = Routine(slots, listOf(Mark(lab.course, monday, lab.start, Status.SKIPPED), Mark(lab.course, monday - 7, lab.start, Status.WENT)))
            .weekReport(sunday)
        assertEquals(listOf(0, 1, 0, 135, 50), listOf(r.went, r.skipped, r.cancelled, r.freeMinutes, r.percent))
        assertEquals("Below the limit. Time to meet your teachers in person.", r.comment)
    }

    @Test fun boardSearchNeedsEveryWord() {
        val uri = android.net.Uri.EMPTY
        val photos = listOf(BoardPhoto(uri, "Theory of Computation", "a"), BoardPhoto(uri, "Microprocessors", "b"))
        val texts = mapOf("a" to "Turing\nmachine accepts", "b" to "8085 machine cycle")
        fun find(q: String) = photos.search(q, texts).map { it.name }
        assertEquals(listOf("a"), find("turing MACHINE"))
        assertEquals(listOf("a", "b"), find("machine"))
        assertEquals(listOf("b"), find("micro cycle"))
        assertEquals(listOf("a", "b"), find("  "))
        assertEquals(emptyList<String>(), find("laplace"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1500dp-xhdpi")
class PlanScreenTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun save(name: String, bitmap: Bitmap) = System.getenv("SHOTS")?.let { folder ->
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun qrCodesCanBeRead() {
        for (attendance in listOf(true, false)) {
            val text = ShareCode.write(student("Asha", 17, 20), attendance)
            println("QR characters: ${text.length}")
            val card = qrCard(text, "Asha's attendance")!!
            save("9-qr-$attendance", card)
            assertEquals(text, readQr(card))
            // A screenshot sent through a chat app: smaller, squashed, with other things around it
            val screen = Bitmap.createBitmap(1080, 2300, Bitmap.Config.ARGB_8888)
            Canvas(screen).apply { drawColor(0xFF303234.toInt()); drawBitmap(card, 90f, 600f, null) }
            val sent = ByteArrayOutputStream()
            Bitmap.createScaledBitmap(screen, 751, 1600, true).compress(Bitmap.CompressFormat.JPEG, 60, sent)
            val file = File.createTempFile("sent", ".jpg").apply { writeBytes(sent.toByteArray()); deleteOnExit() }
            assertEquals(text, readQr(ui.activity, android.net.Uri.fromFile(file)))
        }
        assertNull(qrCard("x".repeat(5000), ""))
        assertNull(readQr(Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)))
        val notAPicture = File.createTempFile("sent", ".jpg").apply { writeText("hello"); deleteOnExit() }
        assertNull(readQr(ui.activity, android.net.Uri.fromFile(notAPicture)))
    }

    @Test fun reportCardDraws() {
        save("10-report", reportCard(WeekReport(sunday.minusDays(6), sunday, 9, 4, 2, 435, 81, 75)))
    }

    @Test fun planShowsHolidaysAndGang() {
        val routine = Routine(slots, baselines = courses.map { Baseline(it, 17, 20) })
        ui.setContent {
            SkipWiseTheme { Surface {
                PlanScreen(routine, sunday, "Asha", 40, listOf(student("Ram", 1, 40), student("Sita", 20, 20)), PlanActions())
            } }
        }
        ui.onNodeWithText("Friday, 1 January").assertExists()
        ui.onNodeWithText("Miss Computer Graphics and Visualization, Microprocessors").assertExists()
        ui.onNodeWithText("Sita").assertExists()
        val view = ui.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(bitmap)) }
        save("8-plan", bitmap)
    }
}
