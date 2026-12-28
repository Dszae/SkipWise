package app.skipwise

data class Tally(val attended: Int, val held: Int) {
    /** Rounded down, so 74.9% never shows as 75%. */
    val percent get() = if (held == 0) 0 else attended * 100 / held

    /** Classes that can be missed while staying at or above [min]. Negative when already below. */
    fun canSkip(min: Int) = attended * 100 / min - held

    /** Classes in a row to attend to climb back to [min]. */
    fun mustAttend(min: Int): Int {
        val missing = min * held - 100 * attended
        return if (missing <= 0) 0 else (missing + 99 - min) / (100 - min)
    }
}

data class Verdict(val safe: Boolean, val text: String)

fun Tally.verdict(min: Int): Verdict {
    val skips = canSkip(min)
    return when {
        held == 0 -> Verdict(false, "Go. No attendance recorded yet.")
        skips > 0 -> Verdict(true, "You can skip $skips more.")
        skips == 0 -> Verdict(false, "Go. Skip this and you're at ${Tally(attended, held + 1).percent}%.")
        else -> mustAttend(min).let { n ->
            Verdict(false, "Go. You need the next ${if (n == 1) "class" else "$n classes"} to get back to $min%.")
        }
    }
}

/** The number people open the app for. */
fun Tally.skipFigure(min: Int) = canSkip(min).let { if (held > 0 && it > 0) "$it" else "Go" }

/** The line that goes with [skipFigure]. */
fun Tally.reason(min: Int) = when {
    held == 0 -> "No attendance recorded yet"
    canSkip(min) > 0 -> "You're at $percent% and need $min%"
    else -> verdict(min).text.removePrefix("Go. ").removeSuffix(".")
}

fun tally(course: String, marks: List<Mark>, baselines: List<Baseline>): Tally {
    val before = baselines.find { it.course == course }
    val mine = marks.filter { it.course == course }
    val went = mine.count { it.status == Status.WENT }
    val skipped = mine.count { it.status == Status.SKIPPED }
    return Tally((before?.attended ?: 0) + went, (before?.held ?: 0) + went + skipped)
}

/** Null when the typed numbers can't be right, such as attending more classes than were held. */
fun readBaseline(course: String, attended: String, held: String): Baseline? {
    val a = attended.trim().toIntOrNull() ?: return null
    val h = held.trim().toIntOrNull() ?: return null
    return if (a in 0..h && h <= 1000) Baseline(course, a, h) else null
}
