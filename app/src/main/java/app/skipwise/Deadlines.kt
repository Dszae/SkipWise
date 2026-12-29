package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime

val Deadline.day: LocalDate get() = LocalDate.ofEpochDay(date)

/** The evening before, and the morning of the day. */
val Deadline.alerts: List<LocalDateTime> get() = if (done != 0L) emptyList() else listOf(day.minusDays(1).atTime(18, 0), day.atTime(7, 0))

fun Routine.upcoming(today: LocalDate) = deadlines.filter { it.day >= today && it.done == 0L }.sortedWith(compareBy({ it.date }, { it.id }))

/** Assignments from the last two weeks that were never marked as done. */
fun Routine.late(today: LocalDate) =
    deadlines.filter { !it.exam && it.done == 0L && it.day < today && it.day >= today.minusDays(14) }.sortedBy { it.date }

fun countdown(day: LocalDate, today: LocalDate) = when (val days = day.toEpochDay() - today.toEpochDay()) {
    0L -> "Today"
    1L -> "Tomorrow"
    else -> if (days < 0) "Late" else "In $days days"
}

@Composable
fun DeadlineRow(deadline: Deadline, today: LocalDate, nepali: Boolean, onOpen: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = "Edit", onClick = onOpen).padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(deadline.title, style = MaterialTheme.typography.titleMedium)
        Text(listOf(if (deadline.exam) "Exam" else "Assignment", deadline.subject, deadline.day.short(nepali)).filter { it.isNotBlank() }.joinToString(", "),
            style = MaterialTheme.typography.bodySmall, color = quietText)
    }
    Text(countdown(deadline.day, today), style = MaterialTheme.typography.titleSmall,
        color = if (deadline.day <= today.plusDays(1)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
}

/** Adds a deadline, or changes one that has an id. */
@Composable
fun DeadlineScreen(deadline: Deadline, subjects: List<String>, today: LocalDate, nepali: Boolean, onBack: () -> Unit, onSave: (Deadline) -> Unit, onRemove: () -> Unit) {
    BackHandler(onBack = onBack)
    val isNew = deadline.id == 0
    var title by rememberSaveable { mutableStateOf(deadline.title) }
    var exam by rememberSaveable { mutableStateOf(deadline.exam) }
    var subject by rememberSaveable { mutableStateOf(deadline.subject) }
    var date by rememberSaveable { mutableStateOf(deadline.date.takeUnless { isNew }) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val day = date?.let(LocalDate::ofEpochDay)
    Page(if (isNew) "Add an exam or assignment" else "Edit", null, onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(exam, { exam = true }, { Text("Exam") })
            FilterChip(!exam, { exam = false }, { Text("Assignment") })
        }
        OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(if (exam) "Name, like Mid-term" else "Name, like Lab report 2") },
            singleLine = true, shape = MaterialTheme.shapes.small)
        SideButton(subject.ifEmpty { "Choose a subject" }, Modifier.fillMaxWidth()) { choosing = true }
        DayGrid(day, null, day ?: today, today, nepali) { date = it.toEpochDay() }
        Text(
            when {
                day == null -> "Tap the date"
                day < today -> "That day has passed"
                else -> "${day.short(nepali)}, ${countdown(day, today).lowercase()}. You're reminded at 6 pm the day before and 7 am on the day."
            }, style = MaterialTheme.typography.bodySmall, color = quietText)
        MainButton("Save", Modifier.fillMaxWidth(), title.isNotBlank() && day != null && day >= today) {
            onSave(deadline.copy(title = title.trim(), subject = subject, date = date!!, exam = exam))
        }
        if (!isNew && !deadline.exam) SideButton("Mark as done", Modifier.fillMaxWidth()) { onSave(deadline.copy(done = today.toEpochDay())) }
        if (!isNew) TextButton(onRemove, Modifier.fillMaxWidth()) { Text("Remove", color = MaterialTheme.colorScheme.error) }
    }
    if (choosing) ChoiceDialog("Which subject?", subjects + "No subject", { choosing = false }) {
        choosing = false
        subject = subjects.getOrElse(it) { "" }
    }
}
