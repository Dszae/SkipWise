package app.skipwise

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val shortDate = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.ENGLISH)

class PlanActions(
    val setName: (String) -> Unit = {},
    val setTravel: (Int) -> Unit = {},
    val showCode: () -> Unit = {},
    val scan: () -> Unit = {},
    val removeFriend: (String) -> Unit = {},
    val report: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlanScreen(routine: Routine, today: LocalDate, name: String, travel: Int, friends: List<Student>, actions: PlanActions) {
    val me = remember(routine, today) { routine.student("You", today) }
    val holidays = remember(me) { findHolidays(me, today) }
    val gangDays = remember(me, friends) { if (friends.isEmpty()) emptyList() else findGangDays(listOf(me) + friends, today) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Section("Find me a holiday") {
                for (h in holidays) Column {
                    Text("Skip ${h.date.format(shortDate)}", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text((if (h.daysOff > 1) "${h.daysOff} days off in a row. " else "") +
                        "You'd miss ${h.missed.joinToString(", ") { it.course }}.")
                }
                if (holidays.isEmpty() && me.unknown.isEmpty()) Text("You can't afford a full day off in the next two months. Go to class.")
                if (holidays.isNotEmpty()) Text("Each one assumes you go to everything before it.", style = MaterialTheme.typography.bodySmall)
                if (me.unknown.isNotEmpty()) Text(
                    "Add earlier attendance in the Attendance tab for ${me.unknown.joinToString(", ")}. Days with those classes are left out until then.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Section("Gang bunk") {
                Text("Scan your friends' codes to find a day you can all skip. Your code shows them your attendance.")
                OutlinedTextField(name, { actions.setName(it.take(30)) }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(actions.showCode, enabled = name.isNotBlank()) { Text("Show my code") }
                    OutlinedButton(actions.scan) { Text("Scan a friend") }
                }
                for (day in gangDays) Column {
                    Text(day.date.format(shortDate), style = MaterialTheme.typography.titleMedium)
                    Text(if (day.stuck.isEmpty()) "Everyone can skip." else "Can't skip: ${day.stuck.joinToString(", ")}",
                        color = if (day.stuck.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                for (friend in friends) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${friend.name}, code from ${friend.asOf.format(shortDate)}", Modifier.weight(1f))
                    TextButton({ actions.removeFriend(friend.name) },
                        Modifier.semantics { contentDescription = "Remove ${friend.name}" }) { Text("Remove") }
                }
                if (friends.isNotEmpty()) Text("Scan again now and then. Codes don't update themselves.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Section("Is it worth going?") {
                Text(if (travel == 0) "Set your travel time to get a warning on days with more travel than class."
                    else "Travel each way: $travel minutes")
                Slider(travel.toFloat(), { actions.setTravel((it / 5).roundToInt() * 5) },
                    Modifier.semantics { contentDescription = "Travel minutes each way" }, valueRange = 0f..120f, steps = 23)
            }
        }
        item {
            Section("Damage report") {
                Text("Your week as a picture you can share.")
                Button(actions.report) { Text("Make this week's report") }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Composable
fun PictureDialog(picture: Bitmap, description: String, note: String?, onShare: (() -> Unit)?, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(picture.asImageBitmap(), description,
                Modifier.weight(1f, fill = false).aspectRatio(picture.width / picture.height.toFloat()))
            if (note != null) Text(note)
        }
    },
    confirmButton = { if (onShare != null) TextButton(onShare) { Text("Share") } },
    dismissButton = { TextButton(onDismiss) { Text("Close") } },
)
