package app.skipwise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class LogicTest {
    private val routine = Ics.parse(javaClass.getResource("/routine.ics")!!.readText())

    @Test fun nepaliDates() {
        assertEquals(LocalDate.of(2026, 4, 14), NepaliDate.toAd(2083, 1, 1))
        assertEquals(LocalDate.of(2026, 11, 17), NepaliDate.toAd(2083, 8, 1))
        assertNull(NepaliDate.toAd(2083, 8, 30))
        assertNull(NepaliDate.toAd(2081, 1, 1))
        for (year in 2082..2083) assertEquals(listOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30),
            (1..12).map { NepaliDate.fromAd(NepaliDate.toAd(year, it, 1)!!)!!.monthLength })

        // Every day for a century, there and back
        val first = LocalDate.of(2025, 4, 14)
        assertNull(NepaliDate.fromAd(first.minusDays(1)))
        val days = generateSequence(first) { it.plusDays(1) }.take(36525)
        for (day in days) NepaliDate.fromAd(day)!!.let { assertEquals(day, NepaliDate.toAd(it.year, it.month, it.day)) }
        // Dates from published calendars
        assertEquals("1 Poush", LocalDate.of(2026, 12, 16).short(true))
        assertEquals("1 Magh", LocalDate.of(2027, 1, 15).short(true))
        assertEquals("15 January", LocalDate.of(2027, 1, 15).short(false))

        // Months follow each other with no gap, also where the known years start
        for (nepali in listOf(true, false)) {
            var month = monthOf(first.minusDays(40), nepali)
            while (month.first < LocalDate.of(2028, 12, 1)) {
                val next = monthOf(month.first.plusDays(month.length.toLong()), nepali)
                if (NepaliDate.fromAd(month.first) != null) assertEquals(month.first.plusDays(month.length.toLong()), next.first)
                month = next
            }
        }
    }

    @Test fun collegeRoutineLandsOnItsNamedWeekdays() {
        assertEquals(17, routine.size)
        assertEquals(mapOf(1 to 5, 2 to 3, 3 to 3, 4 to 4, 5 to 2), routine.groupingBy { it.day }.eachCount())
        val lab = routine.first { it.day == 1 }
        assertEquals("Computer Graphics and Visualization (Practical)", lab.course)
        assertEquals("Computer Lab #4 [D-105], Group A", lab.room)
        assertEquals("Dr. Asha Sharma, Bikash Rai", lab.teacher)
        assertEquals(555 to 690, lab.start to lab.end)
        assertEquals(LocalDate.of(2026, 11, 30).toEpochDay(), lab.firstDay)
        // 16 weeks: the last Monday is 15 March
        assertTrue(lab.isOn(LocalDate.of(2027, 3, 15)))
        assertTrue(!lab.isOn(LocalDate.of(2027, 3, 22)))
        assertTrue(!lab.isOn(LocalDate.of(2026, 11, 23)))
    }

    @Test fun ordinaryCalendarFiles() {
        fun ics(vararg events: String) = events.joinToString("\r\n", "BEGIN:VCALENDAR\r\n", "\r\nEND:VCALENDAR") {
            "BEGIN:VEVENT\r\n$it\r\nEND:VEVENT"
        }
        val kathmandu = ZoneId.of("Asia/Kathmandu")
        val utc = Ics.parse(ics("SUMMARY:Phys\r\n ics\r\nDTSTART:20261201T041500Z\r\nDTEND:20261201T051500Z\r\n" +
            "RRULE:FREQ=WEEKLY;BYDAY=TU,TH\r\nBEGIN:VALARM\r\nDESCRIPTION:Reminder\r\nEND:VALARM"), kathmandu)
        assertEquals(listOf(2, 4), utc.map { it.day })
        assertEquals(Triple("Physics", 600, 0), utc[0].run { Triple(subject, start, weeks) })
        val separate = Ics.parse(ics(*listOf("01", "08", "22").map {
            "SUMMARY:Maths\r\nDTSTART:202612${it}T100000\r\nDTEND:202612${it}T110000" }.toTypedArray()), kathmandu)
        assertEquals(1, separate.size)
        assertEquals(4, separate[0].weeks)
        assertEquals(emptyList<Slot>(), Ics.parse("not a calendar"))
        assertEquals(emptyList<Slot>(), Ics.parse(ics("SUMMARY:Bad\r\nDTSTART:20261341T990000\r\nDTEND:x")))
    }

    @Test fun bunkAdviceIsNeverTooGenerousOrTooStrict() {
        assertEquals("You can skip 5 more.", Tally(34, 40).verdict(75).text)
        assertEquals("Go. Skip this and you're at 73%.", Tally(14, 18).verdict(75).text)
        for (min in 50..95 step 5) for (held in 1..60) for (went in 0..held) {
            val t = Tally(went, held)
            fun ok(a: Int, h: Int) = a * 100 >= min * h
            val skips = t.canSkip(min)
            if (ok(went, held)) {
                assertTrue(ok(went, held + skips) && !ok(went, held + skips + 1))
            } else {
                val n = t.mustAttend(min)
                assertTrue(skips < 0 && ok(went + n, held + n) && !ok(went + n - 1, held + n - 1))
            }
        }
    }

    @Test fun cancelledClassesDontCount() {
        val marks = listOf(Status.WENT, Status.SKIPPED, Status.CANCELLED).mapIndexed { i, s -> Mark("A", i.toLong(), 600, s) } +
            Mark("B", 1, 600, Status.SKIPPED)
        assertEquals(Tally(9, 12), tally("A", marks, listOf(Baseline("A", 8, 10))))
    }

    @Test fun earlierAttendanceMustMakeSense() {
        assertEquals(Baseline("A", 8, 10), readBaseline("A", "8", " 10"))
        for ((a, h) in listOf("11" to "10", "" to "10", "-1" to "10", "8" to "", "x" to "10", "1" to "99999999999"))
            assertNull(readBaseline("A", a, h))
    }

    @Test fun remindersFollowEachOther() {
        // Monday: lab 9:15-11:30, next class 11:30
        var at = LocalDateTime.of(2026, 12, 28, 8, 0)
        val times = List(4) { nextNudges(routine, at).also { n -> at = n[0].at } }
        assertEquals(listOf("09:00 false", "11:15 false", "11:30 true", "12:45 false"),
            times.map { "${it[0].at.toLocalTime()} ${it[0].after}" })
        // Friday evening goes on to Monday, and a finished semester goes quiet
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 0), nextNudges(routine, LocalDateTime.of(2027, 1, 1, 18, 0))[0].at)
        assertEquals(emptyList<Nudge>(), nextNudges(routine, LocalDateTime.of(2027, 4, 1, 9, 0)))
    }

    @Test fun boardPhotosGoToTheRightClass() {
        val r = Routine(routine)
        fun at(day: Int, hour: Int, minute: Int, r2: Routine = r) = r2.classAt(LocalDateTime.of(2026, 12, day, hour, minute))?.course
        assertEquals("Theory of Computation", at(28, 11, 30)) // starts as the lab ends
        assertEquals("Computer Graphics and Visualization (Practical)", at(28, 11, 29))
        assertEquals("Communication English", at(28, 15, 30)) // just after the last class
        assertEquals("Communication English", at(28, 20, 0)) // still the last class, in the evening
        assertEquals("Computer Graphics and Visualization (Practical)", at(28, 9, 0)) // before the first one
        assertNull(at(27, 11, 30)) // Sunday
        val off = Mark("Theory of Computation", LocalDate.of(2026, 12, 28).toEpochDay(), 690, Status.CANCELLED)
        assertEquals("Computer Graphics and Visualization (Practical)", at(28, 12, 0, r.copy(marks = listOf(off))))
    }

    @Test fun albumNamesAreSafeFolders() {
        assertEquals("C_C++ _ OOP", albumName("C/C++ : OOP"))
        assertEquals("Class", albumName(" .. "))
        assertEquals("गणित", albumName("गणित"))
        assertEquals(80, albumName("x".repeat(300)).length)
    }

    @Test fun photoGridInBothDirections() {
        val rows = listOf(
            Word("Class Routine", 300, 5), Word("9:15 - 10:45", 200, 50), Word("11:30-1:00", 400, 50),
            Word("Sunday", 50, 100), Word("Monday", 50, 200),
            Word("Maths III", 205, 95), Word("E-305", 200, 110), Word("Physics", 395, 200))
        val expected = listOf(Triple(1, 690 to 780, "Physics"), Triple(7, 555 to 645, "Maths III E-305"))
        fun read(words: List<Word>) = Grid.parse(words).map { Triple(it.day, it.start to it.end, it.subject) }
        assertEquals(expected, read(rows))
        val turned = rows.map { it.copy(x = it.y, y = it.x) }.map { if (it.text == "E-305") it.copy(y = 206) else it }
        assertEquals(expected, read(turned))
        assertEquals(emptyList<Slot>(), Grid.parse(listOf(Word("hello", 1, 1))))
    }
}
