package app.skipwise

import android.util.Size
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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

class ImportActions(val ics: () -> Unit, val photo: () -> Unit, val byHand: () -> Unit, val scan: () -> Unit)

val Status.label get() = when (this) {
    Status.WENT -> "Went"
    Status.SKIPPED -> "Skipped"
    Status.CANCELLED -> "Cancelled"
}

private val weekFromSunday = listOf(7, 1, 2, 3, 4, 5, 6)
fun dayName(day: Int, style: TextStyle = TextStyle.FULL) = DayOfWeek.of(day).getDisplayName(style, Locale.ENGLISH)
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

fun Int.asTime(): String = "%d:%02d %s".format(Locale.ENGLISH, (this / 60 + 11) % 12 + 1, this % 60, if (this < 720) "am" else "pm")
private fun Slot.hours() = "${start.asTime()} – ${end.asTime()}"

@Composable
fun WelcomeScreen(importing: ImportActions) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
) {
    Text("SkipWise", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
    Text("Add your college routine and find out which classes you can afford to skip.",
        Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyLarge)
    Button(importing.ics, Modifier.fillMaxWidth()) { Text("Import .ics file") }
    OutlinedButton(importing.photo, Modifier.fillMaxWidth()) { Text("Import a photo") }
    OutlinedButton(importing.scan, Modifier.fillMaxWidth()) { Text("Scan a classmate's code") }
    TextButton(importing.byHand, Modifier.fillMaxWidth()) { Text("Type it in") }
}

@Composable
fun TodayScreen(
    routine: Routine,
    now: LocalDateTime,
    onMark: (List<Slot>, LocalDate, Status?) -> Unit,
    onPhoto: ((String) -> Unit)?, // null when this phone can't save board photos
    travel: Int = 0,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var offset by rememberSaveable { mutableLongStateOf(0) }
    val date = now.toLocalDate().plusDays(offset)
    val classes = routine.slots.filter { it.isOn(date) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(date.format(dateFormat), style = MaterialTheme.typography.headlineSmall)
            Row {
                TextButton({ offset-- }) { Text("Previous") }
                if (offset != 0L) TextButton({ offset = 0 }) { Text("Today") }
                TextButton({ offset++ }) { Text("Next") }
            }
            if (onPhoto != null && offset == 0L) {
                val current = routine.classAt(now)?.course
                Button({ if (current != null) onPhoto(current) else choosing = true }, Modifier.fillMaxWidth()) {
                    Text(if (current != null) "Board photo for $current" else "Board photo", textAlign = TextAlign.Center)
                }
            }
        }
        // Too late to be useful once the day has started
        val setOff = classes.minOfOrNull { it.start }?.let { date.atStartOfDay().plusMinutes(it.toLong()) }
        if (setOff != null && now < setOff) worthGoing(routine.student("", now.toLocalDate()), date, travel)?.let { warning ->
            item { Text(warning, style = MaterialTheme.typography.titleMedium) }
        }
        if (classes.isEmpty()) item { Text("No classes.", style = MaterialTheme.typography.bodyLarge) }
        items(classes) { slot ->
            ClassCard(slot, routine, cancelWarning(slot, routine.marks, date), started = date.atStartOfDay().plusMinutes(slot.start.toLong()) <= now,
                status = routine.statusOf(slot, date)) { onMark(listOf(slot), date, it) }
        }
        if (classes.any { routine.statusOf(it, date) != Status.CANCELLED }) item {
            TextButton({ onMark(classes, date, Status.CANCELLED) }) { Text("Holiday: cancel all classes") }
        }
    }
    if (choosing && onPhoto != null) CourseDialog("Which subject?", routine.courses, { choosing = false }) {
        choosing = false
        onPhoto(it)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClassCard(slot: Slot, routine: Routine, warning: String?, started: Boolean, status: Status?, onMark: (Status?) -> Unit) {
    val tally = routine.tally(slot.course)
    val verdict = tally.verdict(routine.minPercent)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
            Text(slot.hours(), style = MaterialTheme.typography.labelLarge)
            Text(slot.course, style = MaterialTheme.typography.titleLarge)
            if (slot.room.isNotBlank()) Text(slot.room, style = MaterialTheme.typography.bodyMedium)
            if (status == null) Text(
                verdict.text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium,
                color = if (verdict.safe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
            if (status == null && warning != null) Text(warning)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in Status.entries) FilterChip(
                    selected = status == option,
                    onClick = { onMark(if (status == option) null else option) },
                    // A class can be called off ahead of time, but not attended
                    enabled = started || option == Status.CANCELLED,
                    label = { Text(option.label) },
                )
            }
        }
    }
}

@Composable
fun AttendanceScreen(routine: Routine, onBaseline: (Baseline) -> Unit, onMinPercent: (Int) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Minimum attendance: ${routine.minPercent}%", style = MaterialTheme.typography.titleMedium)
            Slider(
                routine.minPercent.toFloat(), { onMinPercent((it / 5).roundToInt() * 5) },
                Modifier.semantics { contentDescription = "Minimum attendance percent" },
                valueRange = 50f..95f, steps = 8,
            )
        }
        items(routine.courses) { course ->
            val tally = routine.tally(course)
            val verdict = tally.verdict(routine.minPercent)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    Text(course, style = MaterialTheme.typography.titleMedium)
                    if (tally.held > 0) Text("${tally.percent}%, went to ${tally.attended} of ${tally.held}")
                    Text(verdict.text,
                        color = if (verdict.safe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    TextButton({ editing = course }) { Text("Add earlier attendance") }
                }
            }
        }
    }

    editing?.let { course ->
        val before = routine.baselines.find { it.course == course }
        var attended by rememberSaveable(course) { mutableStateOf(before?.attended?.toString().orEmpty()) }
        var held by rememberSaveable(course) { mutableStateOf(before?.held?.toString().orEmpty()) }
        val typed = readBaseline(course, attended, held)
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(course) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Count only classes you haven't marked in this app.")
                    NumberField("Classes held", held) { held = it }
                    NumberField("Classes you went to", attended) { attended = it }
                }
            },
            confirmButton = {
                TextButton({ onBaseline(typed!!); editing = null }, enabled = typed != null) { Text("Save") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineScreen(slots: List<Slot>, importing: ImportActions, onShare: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(importing.byHand) { Text("Edit") }
                OutlinedButton(importing.ics) { Text("Import .ics") }
                OutlinedButton(importing.photo) { Text("Import photo") }
                OutlinedButton(onShare) { Text("Share as QR") }
                OutlinedButton(importing.scan) { Text("Scan QR") }
            }
        }
        for (day in weekFromSunday) {
            val classes = slots.filter { it.day == day }
            if (classes.isEmpty()) continue
            item { Text(dayName(day), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge) }
            items(classes) { SlotRow(it) }
        }
    }
}

@Composable
private fun SlotRow(slot: Slot, modifier: Modifier = Modifier) = Card(modifier.fillMaxWidth()) {
    Column(Modifier.padding(12.dp)) {
        Text(slot.course, style = MaterialTheme.typography.titleMedium)
        Text(slot.hours())
        val details = listOf(slot.room, slot.teacher).filter { it.isNotBlank() }
        if (details.isNotEmpty()) Text(details.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CourseDialog(title: String, courses: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (course in courses) TextButton({ onPick(course) }, Modifier.fillMaxWidth()) {
                Text(course, Modifier.fillMaxWidth())
            }
        }
    },
    confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhotosScreen(photos: List<BoardPhoto>, texts: Map<String, String>, courses: List<String>, onOpen: (BoardPhoto) -> Unit, onMove: (BoardPhoto, String) -> Unit) {
    var moving by remember { mutableStateOf<BoardPhoto?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val found = photos.search(query, texts)
    LazyVerticalGrid(
        GridCells.Adaptive(104.dp), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(if (photos.isEmpty()) "No board photos yet. Take one from the Today tab during class."
                else "Tap a photo to open it. Hold it to move it to another subject.")
        }
        if (photos.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(query, { query = it }, label = { Text("Search the boards") }, singleLine = true)
        }
        if (photos.isNotEmpty() && found.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Nothing found. Handwriting is often misread, so try another word.")
        }
        for ((album, inAlbum) in found.groupBy { it.album }.toSortedMap()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("$album (${inAlbum.size})", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            }
            items(inAlbum, key = { it.uri.toString() }) { photo ->
                Thumbnail(photo, Modifier.combinedClickable(
                    onClickLabel = "Open", onLongClickLabel = "Move to another subject",
                    onLongClick = { moving = photo }, onClick = { onOpen(photo) }))
            }
        }
    }
    moving?.let { photo ->
        CourseDialog("Move to which subject?", courses.filter { albumName(it) != photo.album }, { moving = null }) {
            moving = null
            onMove(photo, it)
        }
    }
}

@Composable
private fun Thumbnail(photo: BoardPhoto, modifier: Modifier) {
    val resolver = LocalContext.current.contentResolver
    val image by produceState<ImageBitmap?>(null, photo.uri) {
        if (boardsSupported) value = withContext(Dispatchers.IO) {
            // Null leaves a plain tile, for example when the photo was just deleted in the gallery
            runCatching { resolver.loadThumbnail(photo.uri, Size(320, 320), null).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
        .semantics { contentDescription = photo.name }.then(modifier)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Check and fix an imported routine before it's saved. Also used to edit the current one. */
@Composable
fun ReviewScreen(drafts: List<Slot>, onChange: (List<Slot>) -> Unit, onCancel: () -> Unit, onSave: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Int?>(null) } // -1 adds a class
    var leaving by rememberSaveable { mutableStateOf(false) }
    BackHandler { leaving = true }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.padding(16.dp)) {
            Text("Check your routine", style = MaterialTheme.typography.headlineSmall)
            Text("Tap a class to fix it. Saving replaces your current routine and keeps your attendance.")
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (day in weekFromSunday) {
                val classes = drafts.withIndex().filter { it.value.day == day }.sortedBy { it.value.start }
                if (classes.isEmpty()) continue
                item { Text(dayName(day), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge) }
                items(classes) { (index, slot) ->
                    SlotRow(slot, Modifier.clickable(onClickLabel = "Edit") { editing = index })
                }
            }
            item { TextButton({ editing = -1 }) { Text("Add a class") } }
        }
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ leaving = true }) { Text("Cancel") }
            Button(onSave, Modifier.weight(1f), enabled = drafts.isNotEmpty()) { Text("Save routine") }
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
