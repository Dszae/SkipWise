package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What can count on the semester map. Names are stored, so they can't change. */
enum class Activity(val label: String) { CLASSES("Classes"), STUDY("Study"), REVISION("Revision"), EXAM_PREP("Exam prep"), ASSIGNMENTS("Assignments") }

val timed = listOf(Activity.STUDY, Activity.REVISION, Activity.EXAM_PREP)

/** What was done over some days. Classes are counted and study is timed, and the two are never added up. */
data class Done(val went: Int = 0, val held: Int = 0, val minutes: Map<Activity, Int> = emptyMap(), val assignments: Int = 0) {
    val studied get() = minutes.values.sum()

    /** 0 for skipping everything, 1 for some, 2 for all. Null without classes. */
    val classLevel get() = if (held == 0) null else if (went == 0) 0 else if (went < held) 1 else 2

    /** Under half an hour, under one hour, under two, or more. 0 for none. */
    val studyLevel get() = when { studied == 0 -> 0; studied < 30 -> 1; studied < 60 -> 2; studied < 120 -> 3; else -> 4 }

    operator fun plus(other: Done) = Done(went + other.went, held + other.held,
        (minutes.keys + other.minutes.keys).associateWith { (minutes[it] ?: 0) + (other.minutes[it] ?: 0) }, assignments + other.assignments)
}

/** What was done each day, counting only [chosen], and one [subject] if given. */
fun Routine.activity(chosen: Set<Activity>, subject: String? = null): Map<Long, Done> {
    val all = buildList {
        if (Activity.CLASSES in chosen) for (m in marks) if (m.status != Status.CANCELLED && (subject == null || subjectOf(m.course) == subject))
            add(m.date to Done(if (m.status == Status.WENT) 1 else 0, 1))
        for (s in sessions) if (s.kind in chosen && (subject == null || s.subject == subject)) add(s.date to Done(minutes = mapOf(s.kind to s.minutes)))
        if (Activity.ASSIGNMENTS in chosen) for (d in deadlines) if (d.done != 0L && (subject == null || d.subject == subject)) add(d.done to Done(assignments = 1))
    }
    return all.groupBy({ it.first }, { it.second }).mapValues { (_, some) -> some.reduce(Done::plus) }
}

data class Streak(val now: Int, val best: Int)

/** College days in a row with every class attended. Days without class don't break it. */
fun classStreak(days: Map<Long, Done>): Streak = streak(days.filterValues { it.held > 0 }.toSortedMap().values.map { it.went == it.held })

/** Days in a row with some study. Today doesn't break it, as there's still time. */
fun studyStreak(days: Map<Long, Done>, today: LocalDate): Streak {
    val studied = days.filterValues { it.studied > 0 }.keys
    val first = studied.minOrNull() ?: return Streak(0, 0)
    val last = today.toEpochDay()
    return streak((first..last).filter { it != last || it in studied }.map { it in studied })
}

private fun streak(days: List<Boolean>): Streak {
    val runs = days.runningFold(0) { run, good -> if (good) run + 1 else 0 }
    return Streak(runs.last(), runs.max())
}

/** The first day of the semester: from the routine, or else the first thing recorded. At most a year back. */
fun Routine.semesterStart(today: LocalDate, days: Set<Long>): LocalDate {
    val start = slots.map { it.firstDay }.filter { it in 1..today.toEpochDay() }.minOrNull() ?: days.minOrNull() ?: today.toEpochDay()
    return LocalDate.ofEpochDay(start).coerceIn(today.minusDays(364), today)
}

fun Int.asDuration() = when { this < 60 -> "$this min"; this % 60 == 0 -> "${this / 60} h"; else -> "${this / 60} h ${this % 60} min" }

private val dayTitle = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val monthName = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

// Distinct with normal vision. With colour blindness they're close, so classes always sit above study
private val classColor @Composable get() = if (isSystemInDarkTheme()) Color(0xFF4FA37C) else Color(0xFF14855A)
private val studyColor @Composable get() = if (isSystemInDarkTheme()) Color(0xFFC98A1B) else Color(0xFFB7791F)
private val classShades = listOf(.18f, .5f, 1f)
private val studyShades = listOf(0f, .3f, .55f, .8f, 1f)

private fun Done.summary() = listOfNotNull(
    if (held > 0) "went to $went of $held ${if (held == 1) "class" else "classes"}" else null,
    if (studied > 0) "studied ${studied.asDuration()}" else null,
    if (assignments > 0) "$assignments ${if (assignments == 1) "assignment" else "assignments"} done" else null,
).joinToString(", ").ifEmpty { "nothing recorded" }.replaceFirstChar { it.uppercase() }

class ActivityActions(
    val choose: (Set<Activity>) -> Unit = {},
    val add: (Session) -> Unit = {},
    val remove: (Session) -> Unit = {},
    val reopen: (Deadline) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(routine: Routine, today: LocalDate, chosen: Set<Activity>, actions: ActivityActions, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val days = remember(routine, chosen) { routine.activity(chosen) }
    val start = remember(routine, days, today) { routine.semesterStart(today, days.keys) }
    var picked by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    val day = LocalDate.ofEpochDay(picked)

    Page("Semester activity", "Tap a day to see it or add study time", onBack) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (one in Activity.entries) FilterChip(one in chosen, { actions.choose(if (one in chosen) chosen - one else chosen + one) }, { Text(one.label) })
        }
        Panel { SemesterMap(days, start, today, day, Activity.CLASSES in chosen, timed.any { it in chosen }, Activity.ASSIGNMENTS in chosen) { picked = it.toEpochDay() } }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(day.format(dayTitle), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconAction(R.drawable.ic_previous, "Previous day") { if (day > start) picked-- }
            IconAction(R.drawable.ic_next, "Next day") { if (day < today) picked++ }
        }
        DayDetail(routine, day, days[picked] ?: Done(), actions)

        SectionTitle("Summary")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("This week", "This month", "Semester").forEachIndexed { i, title -> FilterChip(period == i, { period = i }, { Text(title) }) }
        }
        val from = when (period) { 0 -> today.minusDays(today.dayOfWeek.value % 7L); 1 -> today.withDayOfMonth(1); else -> start }.toEpochDay()
        fun Map<Long, Done>.total() = filterKeys { it in from..today.toEpochDay() }.values.fold(Done(), Done::plus)
        val total = days.total()
        Panel {
            val rows = buildList {
                if (Activity.CLASSES in chosen) add("Classes attended" to "${total.went} of ${total.held}")
                for (kind in timed) if (kind in chosen) add(kind.label to (total.minutes[kind] ?: 0).asDuration())
                if (Activity.ASSIGNMENTS in chosen) add("Assignments done" to "${total.assignments}")
            }
            if (rows.isEmpty()) Text("Choose something to count at the top", Modifier.padding(16.dp), color = quietText)
            rows.forEachIndexed { i, (label, value) -> if (i > 0) Hairline(); Fact(label, value) }
        }

        val subjects = (routine.slots.map { it.subject } + routine.sessions.map { it.subject }).filter { it.isNotBlank() }.distinct().sorted()
            .map { it to routine.activity(chosen, it).total() }.filter { it.second != Done() }
        if (subjects.isNotEmpty()) {
            SectionTitle("By subject")
            Panel {
                subjects.forEachIndexed { i, (subject, done) ->
                    if (i > 0) Hairline()
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(subject, style = MaterialTheme.typography.titleSmall)
                        Text(done.summary(), style = MaterialTheme.typography.bodySmall, color = quietText)
                    }
                }
            }
        }

        SectionTitle("Streaks and records")
        val attended = classStreak(days)
        val studied = studyStreak(days, today)
        Panel {
            Fact("College days without skipping", "${attended.now}")
            Hairline()
            Fact("Your best", "${attended.best}")
            Hairline()
            Fact("Days studied in a row", "${studied.now}")
            Hairline()
            Fact("Your best", "${studied.best}")
            days.maxByOrNull { it.value.studied }?.takeIf { it.value.studied > 0 }?.let { (date, done) ->
                Hairline()
                Fact("Longest study day, ${LocalDate.ofEpochDay(date).short(usesNepaliDates())}", done.studied.asDuration())
            }
        }
    }
}

/** What happened on one day, with a way to add study time to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayDetail(routine: Routine, day: LocalDate, done: Done, actions: ActivityActions) {
    val date = day.toEpochDay()
    var adding by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(Activity.STUDY) }
    var subject by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val subjects = routine.slots.map { it.subject }.distinct().sorted()
    Panel {
        Text(done.summary(), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
        for (s in routine.sessions.filter { it.date == date }) {
            Hairline()
            Undoable(listOf(s.kind.label, s.subject, s.minutes.asDuration()).filter { it.isNotBlank() }.joinToString(", "), "Remove") { actions.remove(s) }
        }
        for (d in routine.deadlines.filter { it.done == date }) {
            Hairline()
            Undoable("${d.title}, done", "Undo") { actions.reopen(d) }
        }
        Hairline()
        if (!adding) TextButton({ adding = true }, Modifier.fillMaxWidth().padding(4.dp)) { Text("Add study time") }
        else Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (one in timed) FilterChip(kind == one, { kind = one }, { Text(one.label) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (n in listOf(15, 30, 45, 60, 90, 120, 180)) FilterChip(minutes == n, { minutes = n }, { Text(n.asDuration()) })
            }
            SideButton(subject.ifEmpty { "Choose a subject" }, Modifier.fillMaxWidth()) { choosing = true }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton("Cancel") { adding = false }
                MainButton("Add ${minutes.asDuration()}", Modifier.weight(1f)) {
                    actions.add(Session(date = date, kind = kind, subject = subject, minutes = minutes))
                    adding = false
                }
            }
        }
    }
    if (choosing) ChoiceDialog("Which subject?", subjects + "No subject", { choosing = false }) { choosing = false; subject = subjects.getOrElse(it) { "" } }
}

@Composable
private fun Undoable(text: String, action: String, onClick: () -> Unit) = Row(Modifier.padding(16.dp, 4.dp, 4.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick, Modifier.semantics { contentDescription = "$action $text" }) { Text(action) }
}

/** A column per week, Sunday at the top. Classes fill the upper half of a day and study the lower half, so neither stands in for the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SemesterMap(days: Map<Long, Done>, start: LocalDate, today: LocalDate, picked: LocalDate, classes: Boolean, study: Boolean, assignments: Boolean, onPick: (LocalDate) -> Unit) {
    val firstWeek = start.minusDays(start.dayOfWeek.value % 7L)
    val weeks = generateSequence(firstWeek) { it.plusDays(7) }.takeWhile { it <= today }.toList()
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
        LazyRow(state = rememberLazyListState(weeks.lastIndex), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(weeks) { sunday ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Named over the week its first day falls in
                    val month = (0L..6L).map(sunday::plusDays).find { it.dayOfMonth == 1 && it <= today } ?: sunday.takeIf { it == firstWeek }
                    Box(Modifier.height(16.dp).width(28.dp)) {
                        if (month != null) Text(month.format(monthName), style = MaterialTheme.typography.labelSmall, color = quietText, maxLines = 1, softWrap = false)
                    }
                    for (i in 0L..6L) {
                        val day = sunday.plusDays(i)
                        if (day < start || day > today) { Box(Modifier.size(28.dp)); continue }
                        val done = days[day.toEpochDay()] ?: Done()
                        Column(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(empty)
                            .then(if (day == picked) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(6.dp)) else Modifier)
                            .selectable(day == picked) { onPick(day) }
                            .semantics { contentDescription = "${day.format(dayTitle)}. ${done.summary()}" }) {
                            if (classes) Box(Modifier.weight(1f).fillMaxWidth().background(done.classLevel?.let { classColor.copy(alpha = classShades[it]) } ?: Color.Transparent))
                            if (study || assignments) Box(Modifier.weight(1f).fillMaxWidth().background(studyColor.copy(alpha = studyShades[done.studyLevel])), Alignment.Center) {
                                if (done.assignments > 0) Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
                            }
                        }
                    }
                }
            }
        }
        if (classes) Legend("Classes", classColor, listOf("none" to classShades[0], "some" to classShades[1], "all" to classShades[2]))
        if (study) Legend("Study", studyColor, listOf("under 30 min" to studyShades[1], "under 1 h" to studyShades[2], "under 2 h" to studyShades[3], "2 h or more" to studyShades[4]))
        if (assignments) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
            Text("Assignment done", style = MaterialTheme.typography.labelSmall, color = quietText)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(title: String, color: Color, steps: List<Pair<String, Float>>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(title, style = MaterialTheme.typography.labelMedium)
    for ((label, shade) in steps) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).background(color.copy(alpha = shade)))
        Text(label, style = MaterialTheme.typography.labelSmall, color = quietText)
    }
}
