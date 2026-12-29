package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Where attendance can end up when [left] more classes are held. */
class Outlook(now: Tally, val left: Int, min: Int) {
    private val total = now.held + left
    /** How many of the classes left can be missed. Negative when going to all of them still isn't enough. */
    val canMiss = now.attended + left - (min * total + 99) / 100
    val best = Tally(now.attended + left, total)
    val worst = Tally(now.attended, total)
}

/** The attendance now, then after each class: true for going, false for missing it. */
fun Tally.after(classes: List<Boolean>): List<Tally> =
    classes.runningFold(this) { tally, went -> Tally(tally.attended + if (went) 1 else 0, tally.held + 1) }

/** The last day of a course's semester, or null when the routine doesn't say. */
fun Routine.lastDay(course: String): LocalDate? = slots.filter { it.course == course }
    .takeIf { mine -> mine.isNotEmpty() && mine.all { it.weeks > 0 } }?.maxOf { LocalDate.ofEpochDay(it.firstDay + it.weeks * 7L - 1) }

/** Classes of a course from [today] to [until] that aren't marked or cancelled yet. */
fun Routine.classesLeft(course: String, today: LocalDate, until: LocalDate): List<Mark> {
    val marked = marks.filter { it.course == course }.map { it.date to it.start }.toSet()
    return copy(slots = slots.filter { it.course == course }).classesBetween(today, minOf(until, today.plusWeeks(52)))
        .filter { (it.date to it.start) !in marked }.sortedWith(compareBy({ it.date }, { it.start }))
}

private val classDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

/** One subject: where it stands, and what happens if the coming classes are attended or missed. */
@Composable
fun CourseScreen(course: String, routine: Routine, today: LocalDate, onBaseline: (Baseline) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val min = routine.minPercent
    val now = routine.tally(course)
    val end = remember(routine, course) { routine.lastDay(course) }
    var weeks by rememberSaveable { mutableIntStateOf(8) }
    val left = remember(routine, course, today, weeks) { routine.classesLeft(course, today, end ?: today.plusDays(weeks * 7L - 1)) }
    var missed by rememberSaveable(left.size) { mutableStateOf(emptyList<Int>()) } // places in the list of classes left
    var choosing by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val outlook = Outlook(now, left.size, min)
    val path = remember(now, left.size, missed) { now.after(left.indices.map { it !in missed }) }

    Page(course, null, onBack) {
        Panel {
            Fact("Attendance now", if (now.held == 0) "Nothing recorded" else "${now.percent}%")
            Hairline()
            Fact("College minimum", "$min%")
            Hairline()
            Fact("Classes held", "${now.held}")
            Hairline()
            Fact("Attended", "${now.attended}")
            Hairline()
            Fact("Missed", "${now.held - now.attended}")
            Hairline()
            if (now.held > 0 && now.canSkip(min) < 0) Fact("To attend in a row", "${now.mustAttend(min)}")
            else Fact("Can miss right now", "${now.canSkip(min).coerceAtLeast(0)}")
        }
        SideButton("Add earlier attendance", Modifier.fillMaxWidth()) { editing = true }

        SectionTitle("What if")
        if (end == null) Panel {
            Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) {
                Row {
                    Text("Weeks left in the semester", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text("$weeks", style = MaterialTheme.typography.titleMedium)
                }
                Slider(weeks.toFloat(), { weeks = it.roundToInt() }, Modifier.semantics { contentDescription = "Weeks left in the semester" },
                    valueRange = 1f..26f, steps = 24, colors = quietSlider())
                Text("Your routine doesn't say when the semester ends", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = quietText)
            }
        }
        if (left.isEmpty()) Text("There are no more classes of this subject in your routine, so nothing here can change.",
            style = MaterialTheme.typography.bodyMedium, color = quietText)
        else {
            val final = path.last()
            BoardPanel {
                Text(when {
                    missed.isEmpty() -> "If you go to all ${left.size} classes left"
                    missed.size == left.size -> "If you miss all ${left.size} classes left"
                    else -> "If you miss ${missed.size} of the ${left.size} classes left"
                }, style = MaterialTheme.typography.labelLarge, color = Board.quiet)
                Text("${final.percent}%", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.displayMedium, color = Board.gold)
                Text(if (final.canSkip(min) >= 0) "Enough for the $min% you need" else "Below the $min% you need",
                    style = MaterialTheme.typography.bodyMedium, color = Board.quiet)
                PercentLine(path.filter { it.held > 0 }, min)
            }
            Text(when {
                outlook.canMiss < 0 -> "Even going to every class left gets you to ${outlook.best.percent}%, not $min%. Talk to your department soon."
                outlook.canMiss == 0 -> "You have to go to every class left to finish at $min%."
                outlook.canMiss >= left.size -> "You'd still finish above $min% if you missed every class left."
                else -> "You can miss ${outlook.canMiss} of the ${left.size} classes left and still finish at $min%."
            }, style = MaterialTheme.typography.bodyMedium)
            Panel {
                Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) {
                    Row {
                        Text("Classes to miss", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text("${missed.size}", style = MaterialTheme.typography.titleMedium)
                    }
                    Slider(missed.size.toFloat(), { missed = (0 until it.roundToInt()).toList() },
                        Modifier.semantics { contentDescription = "Classes to miss" }, valueRange = 0f..left.size.toFloat(), colors = quietSlider())
                    Row {
                        TextButton({ missed = emptyList() }) { Text("Go to all") }
                        TextButton({ missed = left.indices.toList() }) { Text("Miss all") }
                        TextButton({ choosing = !choosing }) { Text(if (choosing) "Hide classes" else "Choose classes") }
                    }
                }
                if (choosing) left.forEachIndexed { i, one ->
                    Hairline()
                    val going = i !in missed
                    Row(Modifier.fillMaxWidth().toggleable(going, role = Role.Checkbox) { missed = if (it) missed - i else (missed + i).sorted() }
                        .padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Checkbox(going, null)
                        Text("${LocalDate.ofEpochDay(one.date).format(classDay)}, ${one.start.asTime()}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${path[i + 1].percent}%", style = MaterialTheme.typography.titleSmall,
                            color = if (path[i + 1].canSkip(min) >= 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    }
                }
            }
            Text("This only tries things out. Your recorded attendance doesn't change.", style = MaterialTheme.typography.bodySmall, color = quietText)
        }
    }
    if (editing) BaselineDialog(course, routine.baselines.find { it.course == course }, { editing = false }) { onBaseline(it); editing = false }
}

@Composable
fun Fact(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(16.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = quietText)
    Text(value, style = MaterialTheme.typography.titleMedium)
}

/** The percentage class by class, with a dashed line at the college's limit. */
@Composable
private fun PercentLine(path: List<Tally>, min: Int) {
    if (path.isEmpty()) return
    fun exact(tally: Tally) = tally.attended * 100f / tally.held
    val floor = (minOf(path.minOf(::exact), min.toFloat()) - 5).coerceAtLeast(0f)
    val said = "Attendance goes from ${path.first().percent}% to ${path.last().percent}%, lowest ${path.minOf { it.percent }}%. The limit is $min%."
    Canvas(Modifier.fillMaxWidth().padding(top = 16.dp).height(96.dp).semantics { contentDescription = said }) {
        val inset = 5.dp.toPx()
        fun y(percent: Float) = inset + (size.height - 2 * inset) * (100 - percent) / (100 - floor)
        fun x(i: Int) = inset + (size.width - 2 * inset) * i / (path.size - 1).coerceAtLeast(1)
        drawLine(Board.quiet, Offset(0f, y(min.toFloat())), Offset(size.width, y(min.toFloat())), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        drawPath(Path().apply {
            path.forEachIndexed { i, tally -> if (i == 0) moveTo(x(i), y(exact(tally))) else lineTo(x(i), y(exact(tally))) }
        }, Board.gold, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Board.gold, 4.dp.toPx(), Offset(x(path.lastIndex), y(exact(path.last()))))
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween) {
        for (label in listOf("Now", "Dashed line: $min%", "End")) Text(label, style = MaterialTheme.typography.labelSmall, color = Board.quiet)
    }
}

@Composable
private fun BaselineDialog(course: String, before: Baseline?, onDismiss: () -> Unit, onSave: (Baseline) -> Unit) {
    var attended by rememberSaveable { mutableStateOf(before?.attended?.toString().orEmpty()) }
    var held by rememberSaveable { mutableStateOf(before?.held?.toString().orEmpty()) }
    val typed = readBaseline(course, attended, held)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(course) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Count only classes you haven't marked in this app.")
                NumberField("Classes held", held) { held = it }
                NumberField("Classes you went to", attended) { attended = it }
            }
        },
        confirmButton = { TextButton({ onSave(typed!!) }, enabled = typed != null) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)
