package app.skipwise

import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ImportActions(val ics: () -> Unit, val photo: () -> Unit, val byHand: () -> Unit, val scan: () -> Unit, val restore: () -> Unit)

val Status.label get() = when (this) {
    Status.WENT -> "Went"
    Status.SKIPPED -> "Skipped"
    Status.CANCELLED -> "Cancelled"
}

private val weekFromSunday = listOf(7, 1, 2, 3, 4, 5, 6)
fun dayName(day: Int, style: TextStyle = TextStyle.FULL) = DayOfWeek.of(day).getDisplayName(style, Locale.ENGLISH)
private val dayAndMonth = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
private val fullDate = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
val screenPadding = PaddingValues(20.dp, 16.dp, 20.dp, 32.dp)

fun Int.asTime(): String = "%d:%02d %s".format(Locale.ENGLISH, (this / 60 + 11) % 12 + 1, this % 60, if (this < 720) "am" else "pm")
fun Slot.hours() = "${start.asTime()} – ${end.asTime()}"

/** The latest marks for a course, oldest first. Leaves out holidays still to come. */
private fun Routine.register(course: String) =
    marks.filter { it.course == course && it.date <= LocalDate.now().toEpochDay() }.sortedWith(compareBy({ it.date }, { it.start })).takeLast(10).map { it.status }

@Composable
fun WelcomeScreen(importing: ImportActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Text("SkipWise", style = MaterialTheme.typography.titleMedium)
        // A term in a register: mostly ticks, a few well chosen crosses
        val crosses = setOf(8, 17, 22, 33)
        BoardPanel {
            Canvas(Modifier.fillMaxWidth().aspectRatio(7f / 6f)) {
                val cell = size.width / 7
                for (i in 0 until 42) penMark(
                    if (i in crosses) Status.SKIPPED else Status.WENT,
                    Offset((i % 7) * cell + cell * .22f, (i / 7) * cell + cell * .22f), cell * .56f,
                    if (i in crosses) Board.gold else Board.quiet, 2.5.dp.toPx())
            }
        }
        Text("Can I skip this class?", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.displaySmall)
        Text("Add your college routine and get an answer for every class, based on your attendance.",
            Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyLarge, color = quietText)
        MainButton("Import .ics file", Modifier.fillMaxWidth(), onClick = importing.ics)
        SideButton("Use a photo, QR code or type it in", Modifier.fillMaxWidth()) { choosing = true }
        TextButton(importing.restore, Modifier.fillMaxWidth()) { Text("Restore a backup") }
    }
    if (choosing) ChoiceDialog("Add your routine", listOf("Photo of the timetable", "Scan a classmate's code", "Type it in"), { choosing = false }) {
        choosing = false
        when (it) { 0 -> importing.photo(); 1 -> importing.scan(); else -> importing.byHand() }
    }
}

@Composable
fun TodayScreen(
    routine: Routine,
    now: LocalDateTime,
    onMark: (List<Slot>, LocalDate, Status?) -> Unit,
    onPhoto: ((String) -> Unit)?, // null when this phone can't save board photos
    travel: Int = 0,
    onAbout: () -> Unit = {},
    onHoliday: (List<Mark>, Boolean) -> Unit = { _, _ -> },
    nepali: Boolean = usesNepaliDates(),
    onDeadline: (Deadline) -> Unit = {},
    onCatchUp: () -> Unit = {},
    onActivity: () -> Unit = {},
    update: @Composable () -> Unit = {},
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var holiday by rememberSaveable { mutableStateOf(false) }
    // Goes by the routine. A different choice lasts until the next class
    val byTime = routine.classAt(now)?.course
    var chosen by rememberSaveable(byTime, now.toLocalDate().toEpochDay()) { mutableStateOf<String?>(null) }
    var offset by rememberSaveable { mutableLongStateOf(0) }
    val today = now.toLocalDate()
    val date = today.plusDays(offset)
    val classes = routine.slots.filter { it.isOn(date) }
    fun started(slot: Slot) = date.atStartOfDay().plusMinutes(slot.start.toLong()) <= now
    // The class that's on, or the next one
    val focus = if (offset != 0L) null else classes.firstOrNull {
        date.atStartOfDay().plusMinutes(it.end.toLong()) > now && routine.statusOf(it, date) != Status.CANCELLED
    }

    val publicHoliday = if (nepali) PublicHolidays.on(date) else null
    val unmarked = remember(routine, today) { routine.unmarked(today) }.filter { it.date != date.toEpochDay() }

    LazyColumn(contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(dayName(date.dayOfWeek.value), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    Text(listOfNotNull(date.format(dayAndMonth), if (nepali) NepaliDate.fromAd(date)?.run { "$day $monthName $year" } else null).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium, color = quietText)
                    if (publicHoliday != null) Text(publicHoliday.run { name + if (only == null) ", public holiday" else ", holiday for $only" },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (offset != 0L) TextButton({ offset = 0 }) { Text("Today") }
                IconAction(R.drawable.ic_previous, "Previous week") { offset -= 7 }
                IconAction(R.drawable.ic_next, "Next week") { offset += 7 }
                IconAction(R.drawable.ic_info, "About SkipWise", onAbout)
            }
        }
        item { WeekStrip(date, today, routine) { offset = it.toEpochDay() - today.toEpochDay() } }
        item { update() }
        if (unmarked.isNotEmpty() && date <= today) item {
            Panel {
                Row(Modifier.padding(16.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (unmarked.size == 1) "1 class on another day isn't marked, so it doesn't count yet"
                        else "${unmarked.size} classes on other days aren't marked, so they don't count yet",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ offset = unmarked.first().date - today.toEpochDay() }) { Text("Mark") }
                }
            }
        }
        // Too late to be useful once the day has started
        if (classes.isNotEmpty() && !started(classes.minBy { it.start })) worthGoing(routine.student("", today), date, travel)?.let { warning ->
            item { Panel { Text(warning, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) } }
        }
        if (focus != null) item {
            FocusClass(focus, routine, cancelWarning(focus, routine.marks, date), started(focus), routine.statusOf(focus, date)) {
                onMark(listOf(focus), date, it)
            }
        }
        if (onPhoto != null && offset == 0L) item {
            val subject = chosen?.takeIf { it in routine.courses } ?: byTime
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ if (subject != null) onPhoto(subject) else choosing = true }, Modifier.weight(1f).heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(16.dp, 8.dp)) {
                    Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(20.dp))
                    Text(if (subject != null) "Board photo for $subject" else "Board photo", Modifier.padding(start = 12.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (subject != null) TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp)
                    .semantics { contentDescription = "Change the subject for board photos" }) { Text("Change") }
            }
        }
        val upcoming = if (offset == 0L) routine.upcoming(today).take(3) else emptyList()
        if (upcoming.isNotEmpty()) item {
            Panel {
                upcoming.forEachIndexed { i, deadline ->
                    if (i > 0) Hairline()
                    DeadlineRow(deadline, today, nepali) { onDeadline(deadline) }
                }
            }
        }
        val rest = classes.filter { it != focus }
        if (rest.isNotEmpty()) item {
            Panel {
                rest.forEachIndexed { i, slot ->
                    if (i > 0) Hairline()
                    ClassRow(slot, routine, cancelWarning(slot, routine.marks, date), started(slot), routine.statusOf(slot, date)) {
                        onMark(listOf(slot), date, it)
                    }
                }
            }
        }
        if (publicHoliday != null && publicHoliday.only == null && classes.any { routine.statusOf(it, date) == Status.CANCELLED }) item {
            Text("Cancelled for the holiday. If your college has class, tap Cancelled to put it back.",
                style = MaterialTheme.typography.bodySmall, color = quietText)
        }
        if (rest.any { !started(it) && routine.statusOf(it, date) == null }) item {
            Text("Tap a later class to mark it cancelled", style = MaterialTheme.typography.bodySmall, color = quietText)
        }
        if (classes.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Text("No classes", style = MaterialTheme.typography.titleLarge)
                Text("Nothing to skip", style = MaterialTheme.typography.bodyMedium, color = quietText)
            }
        }
        if (offset == 0L) item {
            val missed = remember(routine, today) { routine.toCatchUp(today).filter { it.day >= today.minusDays(14) } }
            val week = remember(routine, today) {
                routine.activity(timed.toSet()).filterKeys { it > today.toEpochDay() - 7 && it <= today.toEpochDay() }.values.sumOf { it.studied }
            }
            Panel {
                if (missed.isNotEmpty()) {
                    GoRow(if (missed.size == 1) "Catch up on 1 missed class" else "Catch up on ${missed.size} missed classes",
                        missed.map { it.course }.distinct().joinToString(", "), onCatchUp)
                    Hairline()
                }
                GoRow("Semester activity", if (week == 0) "No study time in the last 7 days" else "Studied ${week.asDuration()} in the last 7 days", onActivity)
            }
        }
        if (classes.any { routine.statusOf(it, date) != Status.CANCELLED }) item {
            TextButton({ onMark(classes, date, Status.CANCELLED) }, Modifier.fillMaxWidth()) { Text("Holiday, cancel all classes") }
        }
        item { TextButton({ holiday = true }, Modifier.fillMaxWidth()) { Text("Holiday of several days") } }
    }
    if (holiday) HolidayDialog(routine, date, today, nepali, { holiday = false }) { marks, cancel ->
        holiday = false
        onHoliday(marks, cancel)
    }
    if (choosing && onPhoto != null) ChoiceDialog("Which subject?", routine.courses, { choosing = false }) {
        choosing = false
        chosen = routine.courses[it]
        onPhoto(routine.courses[it])
    }
}

@Composable
private fun GoRow(title: String, note: String, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note, style = MaterialTheme.typography.bodySmall, color = quietText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(R.drawable.ic_next), null, Modifier.size(16.dp), tint = quietText)
    }

/** Cancels every class between two dates. When they're all cancelled already, it puts them back. */
@Composable
private fun HolidayDialog(routine: Routine, date: LocalDate, today: LocalDate, nepali: Boolean, onDismiss: () -> Unit, onSave: (List<Mark>, Boolean) -> Unit) {
    var first by rememberSaveable { mutableStateOf<Long?>(null) }
    var last by rememberSaveable { mutableStateOf<Long?>(null) }
    val from = first?.let(LocalDate::ofEpochDay)
    val to = last?.let(LocalDate::ofEpochDay)
    val classes = if (from != null && to != null) routine.classesBetween(from, to) else emptyList()
    val statuses = remember(routine) { routine.marks.associate { Triple(it.course, it.date, it.start) to it.status } }
    fun statusOf(mark: Mark) = statuses[Triple(mark.course, mark.date, mark.start)]
    // Classes already marked as went or skipped did happen, so they stay
    val open = classes.filter { statusOf(it) == null }
    val cancelled = classes.filter { statusOf(it) == Status.CANCELLED }
    val putBack = open.isEmpty() && cancelled.isNotEmpty()
    fun count(n: Int) = if (n == 1) "1 class" else "$n classes"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Holiday of several days", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        from == null -> "Tap the first day off"
                        to == null -> "Now tap the last day off"
                        classes.isEmpty() -> "No classes on those days"
                        putBack -> "These classes are cancelled already"
                        open.isEmpty() -> "You've marked all of these classes already"
                        else -> "${from.short(nepali)} to ${to.short(nepali)}"
                    }, style = MaterialTheme.typography.bodyMedium, color = quietText)
                DayGrid(from, to, date, today, nepali) {
                    if (from == null || to != null || it < from) { first = it.toEpochDay(); last = null } else last = it.toEpochDay()
                }
            }
        },
        confirmButton = {
            TextButton({ onSave(if (putBack) cancelled else open, !putBack) }, enabled = putBack || open.isNotEmpty()) {
                Text(if (putBack) "Put ${count(cancelled.size)} back" else if (open.isEmpty()) "Cancel classes" else "Cancel ${count(open.size)}")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

@Composable
private fun WeekStrip(selected: LocalDate, today: LocalDate, routine: Routine, onSelect: (LocalDate) -> Unit) {
    val sunday = selected.minusDays(selected.dayOfWeek.value % 7L)
    Row {
        for (i in 0L..6L) {
            val day = sunday.plusDays(i)
            val chosen = day == selected
            val busy = routine.slots.any { it.isOn(day) }
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                    .background(if (chosen) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { onSelect(day) }
                    .clearAndSetSemantics { contentDescription = day.format(fullDate); this.selected = chosen; onClick { onSelect(day); true } }
                    .padding(vertical = 8.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                Text(dayName(day.dayOfWeek.value, TextStyle.SHORT), style = MaterialTheme.typography.labelSmall, color = quietText)
                Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleMedium,
                    color = if (day == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Box(Modifier.size(4.dp).background(if (busy) quietText else Color.Transparent, CircleShape))
            }
        }
    }
}

@Composable
private fun FocusClass(slot: Slot, routine: Routine, warning: String?, started: Boolean, status: Status?, onMark: (Status?) -> Unit) = BoardPanel {
    val tally = routine.tally(slot.course)
    val skips = tally.canSkip(routine.minPercent)
    Text(if (started) "Now, until ${slot.end.asTime()}" else "Next, ${slot.start.asTime()}",
        style = MaterialTheme.typography.labelLarge, color = Board.quiet)
    Text(slot.course, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleLarge)
    if (slot.room.isNotBlank()) Text(slot.room, style = MaterialTheme.typography.bodyMedium, color = Board.quiet)
    Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(12.dp)) {
        Text(tally.skipFigure(routine.minPercent), Modifier.alignByBaseline(), style = MaterialTheme.typography.displayLarge, color = Board.gold)
        if (tally.held > 0 && skips > 0) Text(if (skips == 1) "skip left" else "skips left", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
    }
    Text(
        tally.reason(routine.minPercent), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Board.quiet)
    if (warning != null) Text(warning, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Board.gold)
    Register(routine.register(slot.course), Board.chalk, Modifier.padding(top = 16.dp))
    Box(Modifier.padding(top = 20.dp)) {
        if (started || status != null) MarkControl(status, onBoard = true, onMark)
        else CallOff(Board.chalk) { onMark(Status.CANCELLED) }
    }
}

/** A class can be called off ahead of time, but not attended. */
@Composable
private fun CallOff(color: Color, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(0.dp)) {
    Text("Mark as cancelled", color = color)
}

@Composable
private fun ClassRow(slot: Slot, routine: Routine, warning: String?, started: Boolean, status: Status?, onMark: (Status?) -> Unit) {
    val tally = routine.tally(slot.course)
    val figure = tally.skipFigure(routine.minPercent)
    val later = !started && status == null
    var open by rememberSaveable(slot.id, slot.course, slot.start) { mutableStateOf(false) }
    Column(Modifier.clickable(enabled = later, onClickLabel = "Show cancel option") { open = !open }.padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(64.dp)) {
                Text(slot.start.asTime(), style = MaterialTheme.typography.titleSmall)
                Text(slot.end.asTime(), style = MaterialTheme.typography.bodySmall, color = quietText)
            }
            Column(Modifier.weight(1f)) {
                Text(slot.course, style = MaterialTheme.typography.titleMedium)
                if (slot.room.isNotBlank()) Text(slot.room, style = MaterialTheme.typography.bodySmall, color = quietText)
                if (status == null && warning != null) Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (status == null) Column(Modifier.width(48.dp).clearAndSetSemantics { contentDescription = tally.verdict(routine.minPercent).text },
                horizontalAlignment = Alignment.End) {
                Text(figure, style = MaterialTheme.typography.titleLarge,
                    color = if (figure == "Go") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                if (figure != "Go") Text(if (figure == "1") "skip left" else "skips left", style = MaterialTheme.typography.labelSmall, color = quietText, maxLines = 1, softWrap = false)
            }
        }
        if (!later) MarkControl(status, onBoard = false, onMark)
        else if (open) Box(Modifier.padding(start = 80.dp)) { CallOff(quietText) { onMark(Status.CANCELLED) } }
    }
}

@Composable
fun AttendanceScreen(routine: Routine, onCourse: (String) -> Unit, onMinPercent: (Int) -> Unit) {
    val all = routine.courses.map(routine::tally)
    val total = Tally(all.sumOf { it.attended }, all.sumOf { it.held })

    LazyColumn(contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Attendance") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (total.held == 0) "–" else "${total.percent}%", Modifier.alignByBaseline(), style = MaterialTheme.typography.displayMedium)
                Text(if (total.held == 0) "nothing recorded" else "of ${total.held} classes", Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.bodyLarge, color = quietText)
            }
        }
        item {
            Panel {
                Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) {
                    Row {
                        Text("College minimum", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("${routine.minPercent}%", style = MaterialTheme.typography.titleMedium)
                    }
                    Slider(
                        routine.minPercent.toFloat(), { onMinPercent((it / 5).roundToInt() * 5) },
                        Modifier.semantics { contentDescription = "Minimum attendance percent" },
                        valueRange = 50f..95f, steps = 8, colors = quietSlider(),
                    )
                }
            }
        }
        item { Text("Tap a subject to try out skipping or attending, and to add attendance from before you used SkipWise", style = MaterialTheme.typography.bodySmall, color = quietText) }
        item {
            Panel {
                routine.courses.forEachIndexed { i, course ->
                    if (i > 0) Hairline()
                    val tally = routine.tally(course)
                    val verdict = tally.verdict(routine.minPercent)
                    Column(Modifier.clickable(onClickLabel = "Open") { onCourse(course) }.fillMaxWidth().padding(16.dp),
                        Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(course, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            if (tally.held > 0) Text("${tally.percent}%", style = MaterialTheme.typography.titleMedium)
                        }
                        if (tally.held > 0) LimitBar(tally.percent, routine.minPercent)
                        Text(if (tally.held > 0) "Went to ${tally.attended} of ${tally.held}. ${verdict.text.removePrefix("Go. ")}" else "Add your attendance so far",
                            style = MaterialTheme.typography.bodySmall, color = if (verdict.safe || tally.held == 0) quietText else MaterialTheme.colorScheme.error)
                        Register(routine.register(course), MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
fun quietSlider() = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest)

@Composable
fun RoutineScreen(slots: List<Slot>, importing: ImportActions, onShare: () -> Unit) {
    var replacing by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Routine", if (slots.size == 1) "1 class a week" else "${slots.size} classes a week") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton("Share", Modifier.weight(1f), onShare)
                SideButton("Edit", Modifier.weight(1f), importing.byHand)
                SideButton("Replace", Modifier.weight(1f)) { replacing = true }
            }
        }
        dayPanels(slots.withIndex().toList()) { SlotRow(it.value) }
    }
    if (replacing) ChoiceDialog("Replace your routine", listOf("Import .ics file", "Photo of the timetable", "Scan a classmate's code"), { replacing = false }) {
        replacing = false
        when (it) { 0 -> importing.ics(); 1 -> importing.photo(); else -> importing.scan() }
    }
}

private fun LazyListScope.dayPanels(slots: List<IndexedValue<Slot>>, row: @Composable (IndexedValue<Slot>) -> Unit) {
    for (day in weekFromSunday) {
        val classes = slots.filter { it.value.day == day }.sortedBy { it.value.start }
        if (classes.isEmpty()) continue
        item { SectionTitle(dayName(day)) }
        item {
            Panel {
                classes.forEachIndexed { i, slot ->
                    if (i > 0) Hairline()
                    row(slot)
                }
            }
        }
    }
}

@Composable
private fun SlotRow(slot: Slot, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp)) {
    Column(Modifier.width(64.dp)) {
        Text(slot.start.asTime(), style = MaterialTheme.typography.titleSmall)
        Text(slot.end.asTime(), style = MaterialTheme.typography.bodySmall, color = quietText)
    }
    Column(Modifier.weight(1f)) {
        Text(slot.course, style = MaterialTheme.typography.titleMedium)
        for (detail in listOf(slot.room, slot.teacher)) if (detail.isNotBlank())
            Text(detail, style = MaterialTheme.typography.bodySmall, color = quietText)
    }
}

@Composable
fun ChoiceDialog(title: String, choices: List<String>, onDismiss: () -> Unit, onPick: (Int) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            choices.forEachIndexed { i, choice ->
                Text(choice, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).clickable { onPick(i) }.padding(vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun PhotosScreen(photos: List<BoardPhoto>, texts: Map<String, String>, courses: List<String>, onOpen: (BoardPhoto) -> Unit, onDelete: (BoardPhoto) -> Unit, onMove: (BoardPhoto, String) -> Unit) {
    var deleting by remember { mutableStateOf<BoardPhoto?>(null) }
    var moving by remember { mutableStateOf<BoardPhoto?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var byDate by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val tags = photos.flatMap { it.tags }.distinct().sorted()
    val found = photos.search(query, texts).filter { tag !in tags || tag in it.tags }
    LazyVerticalGrid(
        GridCells.Adaptive(96.dp), contentPadding = screenPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        fun wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }
        wide {
            Text(if (photos.isEmpty()) "Take a board photo from Today during class. It's filed under that subject."
                else "Hold a photo to delete or move it", style = MaterialTheme.typography.bodyMedium, color = quietText)
        }
        if (photos.isNotEmpty()) wide {
            OutlinedTextField(query, { query = it }, placeholder = { Text("Search the boards") }, singleLine = true, shape = MaterialTheme.shapes.small)
        }
        if (photos.isNotEmpty()) wide {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(byDate, { byDate = !byDate }, { Text("By date") })
                for (one in tags) FilterChip(tag == one, { tag = if (tag == one) null else one }, { Text(one) })
            }
        }
        if (photos.isNotEmpty() && found.isEmpty()) wide {
            Text("Nothing found. Handwriting is often misread, so try another word.", Modifier.padding(top = 12.dp), color = quietText)
        }
        val groups = if (byDate) found.groupBy { it.taken?.format(fullDate) ?: "No date" } else found.groupBy { it.album }.toSortedMap()
        for ((album, inAlbum) in groups) {
            wide {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { SectionTitle(album) }
                    Text("${inAlbum.size}", style = MaterialTheme.typography.bodyMedium, color = quietText)
                }
            }
            items(inAlbum, key = { it.uri.toString() }) { photo ->
                Thumbnail(photo, Modifier.combinedClickable(
                    onClickLabel = "Open", onLongClickLabel = "Delete or move",
                    onLongClick = { moving = photo }, onClick = { onOpen(photo) }))
            }
        }
    }
    moving?.let { photo ->
        val others = courses.filter { albumName(it) != photo.album }
        ChoiceDialog("Board photo", listOf("Delete photo") + others.map { "Move to $it" }, { moving = null }) {
            moving = null
            if (it == 0) deleting = photo else onMove(photo, others[it - 1])
        }
    }
    deleting?.let { photo ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this photo?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("It's deleted from your gallery too. You can't undo this.") },
            confirmButton = { TextButton({ deleting = null; onDelete(photo) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}

/** The photo at about [size] pixels, or null while it loads. */
@Composable
fun thumbnail(photo: BoardPhoto, size: Int): ImageBitmap? {
    val resolver = LocalContext.current.contentResolver
    val image by produceState<ImageBitmap?>(null, photo.uri) {
        if (boardsSupported) value = withContext(Dispatchers.IO) {
            // Null leaves a plain tile, for example when the photo was just deleted in the gallery
            runCatching { resolver.loadThumbnail(photo.uri, Size(size, size), null).asImageBitmap() }.getOrNull()
        }
    }
    return image
}

@Composable
fun Thumbnail(photo: BoardPhoto, modifier: Modifier, shape: Modifier = Modifier) {
    val image = thumbnail(photo, 320)
    Box(shape.aspectRatio(1f).clip(MaterialTheme.shapes.small)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        .semantics { contentDescription = photo.name }.then(modifier)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Check and fix an imported routine before it's saved. Also used to edit the current one. */
@Composable
fun ReviewScreen(drafts: List<Slot>, saveLabel: String, onChange: (List<Slot>) -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Int?>(null) } // -1 adds a class
    var leaving by rememberSaveable { mutableStateOf(false) }
    BackHandler { leaving = true }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ScreenTitle("Check your routine", "Tap a class to fix it. Your attendance is kept.") }
            dayPanels(drafts.withIndex().toList()) { (index, slot) ->
                SlotRow(slot, Modifier.clickable(onClickLabel = "Edit") { editing = index })
            }
            item { SideButton("Add a class", Modifier.fillMaxWidth().padding(top = 8.dp)) { editing = -1 } }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(20.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            SideButton("Cancel") { leaving = true }
            MainButton(saveLabel, Modifier.weight(1f), drafts.isNotEmpty(), onSave)
        }
    }

    editing?.let { index ->
        // New classes run for the same semester as the rest
        val slot = drafts.getOrNull(index) ?: Slot(subject = "", day = 7, start = 600, end = 660,
            firstDay = drafts.firstOrNull()?.firstDay ?: 0, weeks = drafts.firstOrNull()?.weeks ?: 0)
        SlotDialog(
            slot, isNew = index == -1, onDismiss = { editing = null },
            onDelete = { onChange(drafts.filterIndexed { i, _ -> i != index }); editing = null },
            onSave = { new ->
                onChange(if (index == -1) drafts + new else drafts.mapIndexed { i, old -> if (i == index) new else old })
                editing = null
            },
        )
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        text = { Text("Leave without saving these changes?") },
        confirmButton = { TextButton(onCancel) { Text("Leave") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Stay") } },
    )
}

private fun Int.as24h() = "%d:%02d".format(Locale.ENGLISH, this / 60, this % 60)
private fun String.toMinutes(): Int? {
    val (h, m) = Regex("""(\d{1,2}):(\d{2})""").matchEntire(trim())?.destructured ?: return null
    return if (h.toInt() < 24 && m.toInt() < 60) h.toInt() * 60 + m.toInt() else null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotDialog(slot: Slot, isNew: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (Slot) -> Unit) {
    var subject by rememberSaveable { mutableStateOf(slot.subject) }
    var room by rememberSaveable { mutableStateOf(slot.room) }
    var practical by rememberSaveable { mutableStateOf(slot.practical) }
    var day by rememberSaveable { mutableIntStateOf(slot.day) }
    var start by rememberSaveable { mutableStateOf(slot.start.as24h()) }
    var end by rememberSaveable { mutableStateOf(slot.end.as24h()) }
    val from = start.toMinutes()
    val to = end.toMinutes()
    val timesValid = from != null && to != null && from < to
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Add a class" else "Edit class") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(subject, { subject = it }, label = { Text("Subject") })
                OutlinedTextField(room, { room = it }, label = { Text("Room") })
                FilterChip(practical, { practical = !practical }, { Text("Practical") })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in weekFromSunday) FilterChip(day == d, { day = d }, { Text(dayName(d, TextStyle.SHORT)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { start = it }, Modifier.weight(1f), label = { Text("Starts") }, isError = !timesValid)
                    OutlinedTextField(end, { end = it }, Modifier.weight(1f), label = { Text("Ends") }, isError = !timesValid)
                }
                Text("Use 24-hour time, like 13:45.", style = MaterialTheme.typography.bodySmall)
                if (!isNew) TextButton(onDelete) { Text("Delete class", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                onSave(slot.copy(subject = subject.trim(), room = room.trim(), practical = practical,
                    day = day, start = from!!, end = to!!))
            }, enabled = timesValid && subject.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
