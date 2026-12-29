package app.skipwise

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val weekday = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val longDate = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

class PlanActions(
    val setName: (String) -> Unit = {},
    val setTravel: (Int) -> Unit = {},
    val showCode: () -> Unit = {},
    val scan: () -> Unit = {},
    val removeFriend: (String) -> Unit = {},
    val report: () -> Unit = {},
    val deadline: (Deadline?) -> Unit = {}, // null adds one
)

@Composable
fun PlanScreen(routine: Routine, today: LocalDate, name: String, travel: Int, friends: List<Student>, actions: PlanActions) {
    val me = remember(routine, today) { routine.student("You", today) }
    val holidays = remember(me) { findHolidays(me, today) }
    val gangDays = remember(me, friends) { if (friends.isEmpty()) emptyList() else findGangDays(listOf(me) + friends, today) }

    LazyColumn(contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Plan", "Days off you can afford") }
        holidays.firstOrNull()?.let { best ->
            item {
                BoardPanel {
                    Text("Best day to skip", style = MaterialTheme.typography.labelLarge, color = Board.quiet)
                    Text(best.date.format(longDate), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.headlineSmall)
                    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
                        Text("${best.daysOff}", Modifier.alignByBaseline(), style = MaterialTheme.typography.displayLarge, color = Board.gold)
                        Text(if (best.daysOff == 1) "day off" else "days off in a row", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
                    }
                    Text(best.cost(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Board.quiet)
                }
            }
        }
        if (holidays.size > 1) item {
            Panel {
                holidays.drop(1).forEachIndexed { i, h ->
                    if (i > 0) Hairline()
                    DayRow(h.date, if (h.daysOff == 1) "1 day off" else "${h.daysOff} days off in a row", h.cost(), quietText)
                }
            }
        }
        item {
            Text(when {
                me.unknown.isNotEmpty() -> "Add earlier attendance for ${me.unknown.joinToString(", ")}. Days with those classes are left out until then."
                holidays.isEmpty() -> "You can't afford a full day off in the next two months. Go to class."
                else -> "Each day assumes you go to everything before it"
            }, style = MaterialTheme.typography.bodySmall, color = quietText)
        }

        item { SectionTitle("Exams and assignments") }
        item {
            Panel {
                for (deadline in routine.late(today) + routine.upcoming(today)) {
                    DeadlineRow(deadline, today, usesNepaliDates()) { actions.deadline(deadline) }
                    Hairline()
                }
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text("You get a reminder the evening before and that morning. Exam days are never suggested for skipping.",
                        style = MaterialTheme.typography.bodyMedium, color = quietText)
                    SideButton("Add an exam or assignment", Modifier.fillMaxWidth()) { actions.deadline(null) }
                }
            }
        }

        item { SectionTitle("Gang bunk") }
        item {
            Panel {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text("Scan your friends' codes to find a day you can all skip. Your code shows them your attendance.",
                        style = MaterialTheme.typography.bodyMedium, color = quietText)
                    OutlinedTextField(name, { actions.setName(it.take(30)) }, Modifier.fillMaxWidth(), label = { Text("Your name") },
                        singleLine = true, shape = MaterialTheme.shapes.small)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MainButton("Show my code", Modifier.weight(1f), name.isNotBlank(), actions.showCode)
                        SideButton("Scan a friend", Modifier.weight(1f), actions.scan)
                    }
                }
                for (day in gangDays) {
                    Hairline()
                    DayRow(day.date, if (day.stuck.isEmpty()) "Everyone can skip" else "Everyone but ${day.stuck.joinToString(", ")}", null,
                        if (day.stuck.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                for (friend in friends) {
                    Hairline()
                    Row(Modifier.padding(16.dp, 4.dp, 4.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(friend.name, style = MaterialTheme.typography.titleSmall)
                            Text("Code from ${friend.asOf.format(shortDate)}", style = MaterialTheme.typography.bodySmall, color = quietText)
                        }
                        TextButton({ actions.removeFriend(friend.name) },
                            Modifier.semantics { contentDescription = "Remove ${friend.name}" }) { Text("Remove") }
                    }
                }
            }
        }
        if (friends.isNotEmpty()) item {
            Text("Codes don't update themselves, so scan again now and then", style = MaterialTheme.typography.bodySmall, color = quietText)
        }

        item { SectionTitle("Is it worth going?") }
        item {
            Panel {
                Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)) {
                    Row {
                        Text("Travel each way", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(if (travel == 0) "Not set" else "$travel min", style = MaterialTheme.typography.titleMedium)
                    }
                    Slider(travel.toFloat(), { actions.setTravel((it / 5).roundToInt() * 5) },
                        Modifier.semantics { contentDescription = "Travel minutes each way" }, valueRange = 0f..120f, steps = 23, colors = quietSlider())
                    Text("Today warns you when a day has more travel than class", Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = quietText)
                }
            }
        }

        item { SectionTitle("Damage report") }
        item {
            Panel {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text("Your week as a picture for your story", style = MaterialTheme.typography.bodyMedium, color = quietText)
                    SideButton("Make this week's report", Modifier.fillMaxWidth(), actions.report)
                }
            }
        }
    }
}

private fun Holiday.cost() = "Miss " + missed.joinToString(", ") { it.course }

@Composable
private fun DayRow(date: LocalDate, title: String, note: String?, titleColor: Color) =
    Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.width(64.dp)) {
            Text(date.format(weekday), style = MaterialTheme.typography.titleSmall)
            Text(date.format(shortDate), style = MaterialTheme.typography.bodySmall, color = quietText)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (note == null) titleColor else MaterialTheme.colorScheme.onSurface)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = titleColor)
        }
    }

@Composable
fun PictureDialog(picture: Bitmap, description: String, note: String?, onShare: () -> Unit, onSave: (() -> Unit)?, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(picture.asImageBitmap(), description,
                Modifier.weight(1f, fill = false).aspectRatio(picture.width / picture.height.toFloat()))
            if (note != null) Text(note)
        }
    },
    confirmButton = { TextButton(onShare) { Text("Share") } },
    dismissButton = {
        TextButton(onDismiss) { Text("Close") }
        if (onSave != null) TextButton(onSave) { Text("Save") }
    },
)
