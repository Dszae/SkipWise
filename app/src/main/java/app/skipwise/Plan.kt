package app.skipwise

import java.time.LocalDate

/** What's needed to work out someone's skipping: the user, or a friend whose code was scanned. */
data class Student(
    val name: String,
    val slots: List<Slot>,
    val tallies: Map<String, Tally>,
    val min: Int,
    val asOf: LocalDate, // the day the tallies were true
    val cancelled: Set<Triple<String, Long, Int>> = emptySet(),
    val exams: Set<LocalDate> = emptySet(),
) {
    fun classesOn(date: LocalDate) =
        slots.filter { it.isOn(date) && Triple(it.course, date.toEpochDay(), it.start) !in cancelled }

    /** Courses with no recorded attendance, where any advice would be a guess. */
    val unknown get() = slots.map { it.course }.distinct().filter { (tallies[it]?.held ?: 0) == 0 }

    /**
     * Whether missing all of [date] keeps every subject at the limit, going to everything before it.
     * Staying at the limit that day is enough for the semester: going to later classes only raises it.
     */
    fun canSkip(date: LocalDate): Boolean {
        if (date in exams) return false
        val missed = classesOn(date).groupingBy { it.course }.eachCount()
        if (missed.isEmpty()) return true
        if (missed.keys.any { it in unknown }) return false
        val before = generateSequence(asOf.plusDays(1)) { it.plusDays(1) }.takeWhile { it < date }
            .flatMap(::classesOn).groupingBy { it.course }.eachCount()
        return missed.all { (course, count) ->
            val tally = tallies.getValue(course)
            val until = before[course] ?: 0
            Tally(tally.attended + until, tally.held + until).canSkip(min) >= count
        }
    }
}

fun Routine.student(name: String, today: LocalDate) = Student(
    name, slots, courses.associateWith(::tally), minPercent, today,
    marks.filter { it.status == Status.CANCELLED }.map { Triple(it.course, it.date, it.start) }.toSet(),
    deadlines.filter { it.exam }.map { it.day }.toSet(),
)

/** Every class from [from] to [to], as cancelled. */
fun Routine.classesBetween(from: LocalDate, to: LocalDate): List<Mark> =
    generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.flatMap { date ->
        slots.filter { it.isOn(date) }.map { Mark(it.course, date.toEpochDay(), it.start, Status.CANCELLED) }
    }.toList()

/** Classes from the last two weeks with no answer. They count for nothing, so the percentage is off until they're marked. */
fun Routine.unmarked(today: LocalDate): List<Mark> {
    // A course counts from its first attendance in the app. Anything earlier belongs in the baseline
    val since = marks.filter { it.status != Status.CANCELLED }.groupBy { it.course }.mapValues { (_, mine) -> mine.minOf { it.date } }
    val marked = marks.map { Triple(it.course, it.date, it.start) }.toSet()
    return classesBetween(today.minusDays(14), today.minusDays(1)).filter {
        it.date >= (since[it.course] ?: Long.MAX_VALUE) && Triple(it.course, it.date, it.start) !in marked
    }
}

data class Holiday(val date: LocalDate, val missed: List<Slot>, val daysOff: Int)

/** The best days to skip in the next two months: most days off in a row for the fewest classes. */
fun findHolidays(student: Student, today: LocalDate): List<Holiday> = (1L..60L).map(today::plusDays)
    .filter { student.classesOn(it).isNotEmpty() && student.canSkip(it) }
    .map { date ->
        fun freeRun(step: Long) = generateSequence(date.plusDays(step)) { it.plusDays(step) }
            .take(7).takeWhile { it > today && student.classesOn(it).isEmpty() && it !in student.exams }.count()
        Holiday(date, student.classesOn(date), 1 + freeRun(-1) + freeRun(1))
    }
    .sortedWith(compareBy({ it.missed.size.toDouble() / it.daysOff }, { it.date }))
    .distinctBy { it.date.dayOfWeek }
    .take(3)

data class GangDay(val date: LocalDate, val stuck: List<String>, val missed: Int)

/** Days in the next month when the most people can skip together. */
fun findGangDays(group: List<Student>, today: LocalDate): List<GangDay> = (1L..30L).map(today::plusDays)
    .filter { date -> group.any { it.classesOn(date).isNotEmpty() } }
    .map { date -> GangDay(date, group.filterNot { it.canSkip(date) }.map { it.name }, group.sumOf { it.classesOn(date).size }) }
    .sortedWith(compareBy({ it.stuck.size }, { it.missed }, { it.date }))
    .take(3)

/** Speaks up only when the trip takes at least as long as the classes. */
fun worthGoing(student: Student, date: LocalDate, travelEachWay: Int): String? {
    val minutes = student.classesOn(date).sumOf { it.end - it.start }
    val trip = travelEachWay * 2
    if (minutes == 0 || trip < minutes) return null
    return "$trip minutes of travel for $minutes minutes of class, " +
        if (student.canSkip(date)) "and you can afford to skip it." else "but you can't afford to skip it."
}

/** Warns when a class is often cancelled, judged by its last six times. */
fun cancelWarning(slot: Slot, marks: List<Mark>, today: LocalDate): String? {
    val days = marks.filter { it.date < today.toEpochDay() }.groupBy { it.date }
    fun allCancelled(date: Long) = days[date]?.all { it.status == Status.CANCELLED } == true
    val recent = days.toSortedMap(reverseOrder())
        .filterKeys { LocalDate.ofEpochDay(it).dayOfWeek.value == slot.day }
        // A holiday cancels everything and says nothing about this class. A day with one class needs a cancelled neighbour to tell
        .filterNot { (date, _) -> usesNepaliDates() && PublicHolidays.countrywide(LocalDate.ofEpochDay(date)) }
        .filterNot { (date, day) -> allCancelled(date) && (day.size > 1 || allCancelled(date - 1) || allCancelled(date + 1)) }
        .values.mapNotNull { day -> day.find { it.course == slot.course && it.start == slot.start } }
        .take(6)
    val cancelled = recent.count { it.status == Status.CANCELLED }
    return if (recent.size >= 3 && cancelled * 2 >= recent.size)
        "Cancelled $cancelled of the last ${recent.size} ${dayName(slot.day)}s. Check before you leave home." else null
}

data class WeekReport(
    val from: LocalDate, val to: LocalDate,
    val went: Int, val skipped: Int, val cancelled: Int, val freeMinutes: Int, val percent: Int?, val min: Int,
) {
    val comment get() = when {
        went + skipped + cancelled == 0 -> "Nothing recorded this week. Suspicious."
        went + skipped == 0 -> "Everything got cancelled. The universe skipped for you."
        percent != null && percent < min -> "Below the limit. Time to meet your teachers in person."
        skipped == 0 -> "Didn't skip a single class. Who even are you?"
        skipped > went -> "Your bench has started to forget you."
        else -> "Skipped $skipped and got away with it. Beautiful."
    }
}

/** The seven days ending [today]. */
fun Routine.weekReport(today: LocalDate): WeekReport {
    val from = today.minusDays(6)
    val week = marks.filter { it.date in from.toEpochDay()..today.toEpochDay() }
    val all = courses.map(::tally)
    val held = all.sumOf { it.held }
    return WeekReport(
        from, today,
        week.count { it.status == Status.WENT }, week.count { it.status == Status.SKIPPED },
        week.count { it.status == Status.CANCELLED },
        week.filter { it.status != Status.WENT }.sumOf { m ->
            slots.find { it.course == m.course && it.start == m.start }?.let { it.end - it.start } ?: 0 },
        if (held == 0) null else Tally(all.sumOf { it.attended }, held).percent, minPercent,
    )
}
