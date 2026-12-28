package app.skipwise

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class NepaliDay(val year: Int, val month: Int, val day: Int, val monthLength: Int) {
    val monthName get() = listOf("Baisakh", "Jestha", "Ashadh", "Shrawan", "Bhadra", "Ashwin",
        "Kartik", "Mangsir", "Poush", "Magh", "Falgun", "Chaitra")[month - 1]
}

object NepaliDate {
    private val yearStart = LocalDate.of(2025, 4, 14) // 1 Baisakh 2082
    // Month lengths from github.com/medic/bikram-sambat
    // shortcut: covers 2082-2085 BS, add years when the calendar for them is out
    private val months = listOf(
        listOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2082
        listOf(31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30), // 2083
        listOf(31, 31, 32, 31, 31, 30, 30, 30, 29, 30, 30, 30), // 2084
        listOf(31, 32, 31, 32, 30, 31, 30, 30, 29, 30, 30, 30), // 2085
    )

    fun toAd(year: Int, month: Int, day: Int): LocalDate? {
        val lengths = months.getOrNull(year - 2082) ?: return null
        if (month !in 1..12 || day !in 1..lengths[month - 1]) return null
        val days = months.take(year - 2082).sumOf { it.sum() } + lengths.take(month - 1).sum() + day - 1
        return yearStart.plusDays(days.toLong())
    }

    /** Null outside the years above. */
    fun fromAd(date: LocalDate): NepaliDay? {
        var left = ChronoUnit.DAYS.between(yearStart, date)
        if (left < 0) return null
        for ((y, lengths) in months.withIndex()) for ((m, length) in lengths.withIndex()) {
            if (left < length) return NepaliDay(2082 + y, m + 1, left.toInt() + 1, length)
            left -= length
        }
        return null
    }
}

object Ics {
    private class When(val date: LocalDate, val minutes: Int, val nepali: Boolean)

    private val weekdayInUid = Regex("(${DayOfWeek.entries.joinToString("|")})", RegexOption.IGNORE_CASE)
    private val dateTime = Regex("""(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})\d{2}(Z?))?""")
    private val byDay = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): List<Slot> {
        val lines = text.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").lines()
        val slots = mutableListOf<Slot>()
        var event: MutableMap<String, String>? = null
        for (line in lines) when {
            line == "BEGIN:VEVENT" -> event = mutableMapOf()
            line == "END:VEVENT" -> { event?.let { slots += toSlots(it, zone) }; event = null }
            // Fields after BEGIN:VALARM must not overwrite the class's own
            else -> event?.putIfAbsent(line.substringBefore(':').substringBefore(';'), line.substringAfter(':', ""))
        }
        // Some calendars list every week as its own event: fold those into one weekly class
        return slots.groupBy { it.copy(firstDay = 0, weeks = 0, teacher = "") }.values.map { same ->
            val first = same.minOf { it.firstDay }
            val weeks = if (same.any { it.weeks == 0 }) 0
            else same.maxOf { ((it.firstDay - first) / 7).toInt() + it.weeks }
            same.first().copy(firstDay = first, weeks = weeks)
        }.sortedWith(compareBy({ it.day }, { it.start }))
    }

    private fun toSlots(e: Map<String, String>, zone: ZoneId): List<Slot> {
        val start = parseWhen(e["DTSTART"], zone) ?: return emptyList()
        val end = parseWhen(e["DTEND"], zone) ?: return emptyList()
        if (end.minutes <= start.minutes) return emptyList()

        // Nepali dates can be a day off, but a routine's own weekday name can't
        val named = weekdayInUid.find(e["UID"].orEmpty())?.let { DayOfWeek.valueOf(it.value.uppercase()) }
        val first = if (start.nepali && named != null)
            (-3L..3L).map(start.date::plusDays).first { it.dayOfWeek == named }
        else start.date

        val description = unescape(e["DESCRIPTION"].orEmpty())
        fun field(name: String) =
            Regex("^$name: *(.+)$", RegexOption.MULTILINE).find(description)?.groupValues?.get(1)?.trim()
        val summary = unescape(e["SUMMARY"].orEmpty())
        val group = Regex("""\bGroup \w+\b""").find(summary)?.value

        val rule = e["RRULE"].orEmpty().split(';').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val days = rule["BYDAY"]?.split(',')?.map { byDay.indexOf(it.takeLast(2)) + 1 }?.filter { it > 0 }
            ?.ifEmpty { null } ?: listOf(first.dayOfWeek.value)
        val count = rule["COUNT"]?.toIntOrNull()
        val until = parseWhen(rule["UNTIL"], zone)
        val weeks = when {
            e["RRULE"] == null -> 1
            count != null -> (count + days.size - 1) / days.size
            until != null -> (ChronoUnit.DAYS.between(first, until.date) / 7).toInt().coerceAtLeast(0) + 1
            else -> 0
        }
        return days.map { day ->
            Slot(
                subject = field("Subject") ?: summary.substringBefore(" - ").ifBlank { "Class" },
                practical = field("Type") == "PR",
                teacher = field("Teachers").orEmpty(),
                room = listOfNotNull(unescape(e["LOCATION"].orEmpty()).ifBlank { null }, group).joinToString(", "),
                day = day, start = start.minutes, end = end.minutes, firstDay = first.toEpochDay(), weeks = weeks,
            )
        }
    }

    private fun parseWhen(value: String?, zone: ZoneId): When? {
        val m = dateTime.matchEntire(value ?: return null) ?: return null
        val (y, mo, d, h, min, z) = m.destructured
        val nepali = y.toInt() in 2070..2199 // Nepali years written as if they were English ones
        val date = if (nepali) NepaliDate.toAd(y.toInt(), mo.toInt(), d.toInt())
        else runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()
        val time = runCatching { LocalTime.of(h.ifEmpty { "0" }.toInt(), min.ifEmpty { "0" }.toInt()) }.getOrNull()
        if (date == null || time == null) return null
        val local = if (z.isEmpty()) LocalDateTime.of(date, time)
        else LocalDateTime.of(date, time).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime()
        return When(local.toLocalDate(), local.hour * 60 + local.minute, nepali)
    }

    private fun unescape(s: String) = Regex("""\\(.)""").replace(s) {
        if (it.groupValues[1].equals("n", true)) "\n" else it.groupValues[1]
    }
}

/** Text found in a photo, with the centre of its box. */
data class Word(val text: String, val x: Int, val y: Int)

/**
 * Turns a photographed timetable into draft classes: finds the day names and the time ranges,
 * then puts every other text in the nearest day and time. The user corrects the result.
 */
object Grid {
    private val day = Regex("""(sun|mon|tue|wed|thu|fri|sat)[a-z]*\.?""", RegexOption.IGNORE_CASE)
    private val time = Regex("""(\d{1,2})[:.](\d{2})\s*(?:am|pm)?\s*(?:-|–|—|to)\s*(\d{1,2})[:.](\d{2}).*""", RegexOption.IGNORE_CASE)
    private val dayOrder = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

    fun parse(words: List<Word>): List<Slot> {
        val days = words.filter { day.matches(it.text.trim()) }
            .distinctBy { it.text.trim().take(3).lowercase() }
        val times = words.mapNotNull { w -> range(w.text)?.let { w to it } }.distinctBy { it.second }
        if (days.size < 2 || times.isEmpty()) return emptyList()

        val daysAreRows = days.maxOf { it.y } - days.minOf { it.y } > days.maxOf { it.x } - days.minOf { it.x }
        val dayPos: (Word) -> Int = { if (daysAreRows) it.y else it.x }
        val timePos: (Word) -> Int = { if (daysAreRows) it.x else it.y }
        val dayEdge = firstEdge(days.map(dayPos))
        val timeEdge = firstEdge(times.map { timePos(it.first) })

        return words
            .filter { !day.matches(it.text.trim()) && range(it.text) == null }
            .filter { dayPos(it) >= dayEdge && timePos(it) >= timeEdge } // drops the title and headers
            .groupBy { w ->
                days.minBy { Math.abs(dayPos(it) - dayPos(w)) } to
                    times.minBy { Math.abs(timePos(it.first) - timePos(w)) }.second
            }
            .map { (cell, texts) ->
                Slot(
                    subject = texts.sortedWith(compareBy({ it.y }, { it.x })).joinToString(" ") { it.text.trim() },
                    day = dayOrder.indexOf(cell.first.text.trim().take(3).lowercase()) + 1,
                    start = cell.second.first, end = cell.second.second,
                )
            }
            .sortedWith(compareBy({ it.day }, { it.start }))
    }

    /** Half a cell before the first header, or no limit when there is only one. */
    private fun firstEdge(positions: List<Int>): Int {
        val p = positions.sorted()
        return if (p.size < 2) Int.MIN_VALUE else p[0] - (p[1] - p[0]) / 2
    }

    private fun range(text: String): Pair<Int, Int>? {
        val (h1, m1, h2, m2) = time.matchEntire(text.trim())?.destructured ?: return null
        val start = minutes(h1, m1) ?: return null
        val end = minutes(h2, m2) ?: return null
        return if (end > start) start to end else null
    }

    // Timetables print 1:00 for 1 pm, and classes don't start at 1 to 5 in the morning
    private fun minutes(h: String, m: String): Int? {
        val hour = h.toInt().let { if (it in 1..5) it + 12 else it }
        return if (hour < 24 && m.toInt() < 60) hour * 60 + m.toInt() else null
    }
}
