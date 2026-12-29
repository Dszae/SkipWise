package app.skipwise

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

fun subjectOf(course: String) = course.removeSuffix(" (Practical)")
val Lesson.subject get() = subjectOf(course)
val Lesson.day: LocalDate get() = LocalDate.ofEpochDay(date)
val Lesson.key get() = Triple(course, date, start)

/** A class someone shared: their notes, and the subject's assignments. */
data class SharedLesson(val lesson: Lesson, val homework: List<Deadline>)

fun Routine.lesson(key: Triple<String, Long, Int>) = lessons.find { it.key == key } ?: Lesson(key.first, key.second, key.third)

/** Every class that was held or has notes, newest first. */
fun Routine.timeline(today: LocalDate): List<Lesson> {
    val written = lessons.associateBy { it.key }
    val held = marks.filter { it.status != Status.CANCELLED && it.date <= today.toEpochDay() }.map { Triple(it.course, it.date, it.start) }
    return (held.map { written[it] ?: Lesson(it.first, it.second, it.third) } + lessons).distinct()
        .sortedWith(compareByDescending<Lesson> { it.date }.thenByDescending { it.start })
}

/** Skipped classes that haven't been caught up on, newest first. */
fun Routine.toCatchUp(today: LocalDate): List<Lesson> {
    val skipped = marks.filter { it.status == Status.SKIPPED }.map { Triple(it.course, it.date, it.start) }.toSet()
    return timeline(today).filter { !it.done && it.key in skipped }
}

/** A shared lesson put on the user's own class that day, added below any notes already there. */
fun Routine.merge(shared: Lesson): Lesson {
    val mine = slots.filter { it.course == shared.course && it.isOn(shared.day) }
    val start = if (mine.isEmpty() || mine.any { it.start == shared.start }) shared.start else mine.first().start
    val old = lesson(Triple(shared.course, shared.date, start))
    return when {
        shared.notes.isBlank() || shared.notes in old.notes -> old
        old.notes.isBlank() -> old.copy(notes = shared.notes)
        else -> old.copy(notes = old.notes.trimEnd() + "\n\n" + shared.notes)
    }
}

fun List<BoardPhoto>.of(lesson: Lesson) = filter { it.album == albumName(lesson.course) && it.taken?.toLocalDate() == lesson.day }

class BadFile(message: String) : IOException(message)

/** Files attached to classes, copied into the app so they outlast the original. One folder per class. */
class Materials(private val context: Context) {
    private val root = File(context.filesDir, "materials")
    private fun folder(lesson: Lesson) = File(root, folderName(lesson))

    fun all(): Map<String, List<File>> = root.listFiles().orEmpty().associate { folder ->
        folder.name to folder.listFiles().orEmpty().filter { it.extension != PART }.sortedBy { it.name.lowercase() }
    }

    fun add(lesson: Lesson, uri: Uri) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: File(uri.lastPathSegment.orEmpty()).name
        val type = name.substringAfterLast('.', "").lowercase().ifEmpty { MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri)).orEmpty() }
        if (type !in TYPES) throw BadFile("$name can't be attached. Pick a PDF, a picture, or a Word, PowerPoint, Excel or text file.")
        val folder = folder(lesson)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("No folder")
        val title = albumName(name.substringBeforeLast('.'))
        val target = generateSequence(1) { it + 1 }.map { File(folder, if (it == 1) "$title.$type" else "$title ($it).$type") }.first { !it.exists() }
        // Under another name until it's whole, so a full phone never leaves half a file
        val part = File(folder, "copy.$PART")
        try {
            (resolver.openInputStream(uri) ?: throw IOException("Can't open")).use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        size += n
                        if (size > MAX_BYTES) throw BadFile("$name is over 25 MB, which is too big to attach.")
                        output.write(buffer, 0, n)
                    }
                }
            }
            if (!part.renameTo(target)) throw IOException("Can't rename")
        } finally {
            part.delete()
        }
    }

    companion object {
        private const val PART = "part"
        private const val MAX_BYTES = 25_000_000L
        private val TYPES = setOf("pdf", "jpg", "jpeg", "png", "webp", "heic", "gif", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "odt", "odp", "ods", "txt", "md", "csv")
        fun folderName(lesson: Lesson) = "${lesson.date}-${lesson.start}-${albumName(lesson.course)}"
        fun mimeType(file: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "*/*"
        fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

        fun open(context: Context, file: File) = context.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri(context, file), mimeType(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}

/** Sends a class's notes, files and board photos to another app. */
fun shareLesson(context: Context, lesson: Lesson, files: List<File>, photos: List<BoardPhoto>) {
    val uris = ArrayList(files.map { Materials.uri(context, it) } + photos.map { it.uri })
    val text = listOf("${lesson.course}, ${lesson.day.format(lessonDay)}", lesson.notes).filter { it.isNotBlank() }.joinToString("\n\n")
    val send = Intent(if (uris.isEmpty()) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).putExtra(Intent.EXTRA_TEXT, text)
        .setType(if (uris.isEmpty()) "text/plain" else "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (uris.isNotEmpty()) send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    context.startActivity(Intent.createChooser(send, null))
}

private val lessonDay = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

/** Whether a class has every word of [query] in its subject, notes, file names or board photos. */
private fun Lesson.matches(query: String, files: List<File>, photos: List<BoardPhoto>, texts: Map<String, String>): Boolean {
    val all = (listOf(course, notes) + files.map { it.name } + photos.map { texts[it.name].orEmpty() }).joinToString(" ")
    return query.trim().split(Regex("\\s+")).all { all.contains(it, ignoreCase = true) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LecturesScreen(routine: Routine, today: LocalDate, files: Map<String, List<File>>, photos: List<BoardPhoto>, texts: Map<String, String>,
    onRevise: (String) -> Unit, onScan: () -> Unit, onOpen: (Lesson) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var missedOnly by rememberSaveable { mutableStateOf(false) }
    var subject by rememberSaveable { mutableStateOf<String?>(null) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var revising by rememberSaveable { mutableStateOf(false) }
    val missed = remember(routine, today) { routine.toCatchUp(today) }
    val timeline = remember(routine, today) { routine.timeline(today) }
    val skipped = remember(routine) { routine.marks.filter { it.status == Status.SKIPPED }.map { Triple(it.course, it.date, it.start) }.toSet() }
    val byAlbum = remember(photos) { photos.groupBy { it.album } }
    fun Lesson.files() = files[Materials.folderName(this)].orEmpty()
    fun Lesson.photos() = byAlbum[albumName(course)].orEmpty().of(this)
    val shown = remember(missed, timeline, query, missedOnly, subject, files, photos, texts) {
        (if (missedOnly) missed else timeline).filter { (subject == null || it.course == subject) && (query.isBlank() || it.matches(query, it.files(), it.photos(), texts)) }
    }
    LazyColumn(contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(when (missed.size) {
                0 -> "Notes, files and board photos for each class. Nothing to catch up on."
                1 -> "You have 1 missed class to catch up on"
                else -> "You have ${missed.size} missed classes to catch up on"
            }, style = MaterialTheme.typography.bodyMedium, color = quietText)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton("Revise", Modifier.weight(1f)) { revising = true }
                SideButton("Scan a class", Modifier.weight(1f), onScan)
            }
        }
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search notes, files and boards") }, singleLine = true, shape = MaterialTheme.shapes.small)
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(missedOnly, { missedOnly = !missedOnly }, { Text("To catch up") })
                FilterChip(subject != null, { filtering = true }, { Text(subject ?: "All subjects", maxLines = 1, overflow = TextOverflow.Ellipsis) })
            }
        }
        if (shown.isEmpty()) item {
            Text(if (timeline.isEmpty()) "Classes show up here once you mark them on Today." else "No classes match.",
                Modifier.padding(vertical = 12.dp), color = quietText)
        }
        for ((date, classes) in shown.groupBy { it.date }) {
            item(key = "day$date") { SectionTitle(LocalDate.ofEpochDay(date).format(lessonDay)) }
            item(key = date) {
                Panel {
                    classes.forEachIndexed { i, lesson ->
                        if (i > 0) Hairline()
                        val count = lesson.files().size + lesson.photos().size
                        Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open") { onOpen(lesson) }.padding(16.dp)) {
                            Text(lesson.course, style = MaterialTheme.typography.titleMedium)
                            if (lesson.notes.isNotBlank()) Text(lesson.notes.trim(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(
                                when { lesson.done -> "Done"; lesson.key in skipped -> "Missed"; else -> null },
                                if (count == 0) null else if (count == 1) "1 file or photo" else "$count files and photos",
                                if (lesson.notes.isBlank() && count == 0) "No notes yet" else null,
                            ).joinToString(". "), style = MaterialTheme.typography.bodySmall,
                                color = if (!lesson.done && lesson.key in skipped) MaterialTheme.colorScheme.error else quietText)
                        }
                    }
                }
            }
        }
    }
    if (filtering) ChoiceDialog("Which subject?", listOf("All subjects") + routine.courses, { filtering = false }) { filtering = false; subject = routine.courses.getOrNull(it - 1) }
    if (revising) ChoiceDialog("Revise which subject?", routine.courses, { revising = false }) { revising = false; onRevise(routine.courses[it]) }
}

class LessonActions(
    val save: (Lesson) -> Unit = {},
    val attach: () -> Unit = {},
    val openFile: (File) -> Unit = {},
    val removeFile: (File) -> Unit = {},
    val openPhoto: (BoardPhoto) -> Unit = {},
    val homework: (Deadline?) -> Unit = {}, // null adds one
    val code: () -> Unit = {},
    val send: () -> Unit = {},
)

/** Everything about one class. Notes are saved as they're typed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LessonScreen(lesson: Lesson, missed: Boolean, files: List<File>, photos: List<BoardPhoto>, homework: List<Deadline>, today: LocalDate, actions: LessonActions, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var notes by rememberSaveable(lesson.key) { mutableStateOf(lesson.notes) }
    var removing by remember { mutableStateOf<File?>(null) }
    Page(lesson.course, "${lesson.day.format(lessonDay)}, ${lesson.start.asTime()}" + if (missed) ". You missed this class." else "", onBack) {
        Panel {
            Row(Modifier.fillMaxWidth().toggleable(lesson.done, role = Role.Checkbox) { actions.save(lesson.copy(notes = notes, done = it)) }.padding(16.dp),
                Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Checkbox(lesson.done, null)
                Text(if (missed) "I've caught up on this" else "I know this topic", style = MaterialTheme.typography.titleSmall)
            }
        }
        SectionTitle("What was covered")
        OutlinedTextField(notes, { notes = it; actions.save(lesson.copy(notes = it)) }, Modifier.fillMaxWidth().semantics { contentDescription = "Notes" },
            minLines = 5, shape = MaterialTheme.shapes.small)
        Text("Write a line like \"Inertia: resistance to a change in motion\" or \"F = ma\" and it becomes a flashcard.",
            style = MaterialTheme.typography.bodySmall, color = quietText)

        if (photos.isNotEmpty()) {
            SectionTitle("Board photos")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (photo in photos) Thumbnail(photo, Modifier.clickable(onClickLabel = "Open") { actions.openPhoto(photo) }, Modifier.size(96.dp))
            }
        }
        SectionTitle("Files")
        Panel {
            for (file in files) {
                Row(Modifier.padding(16.dp, 4.dp, 4.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(file.name, Modifier.weight(1f).clickable(onClickLabel = "Open") { actions.openFile(file) }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ removing = file }, Modifier.semantics { contentDescription = "Remove ${file.name}" }) { Text("Remove") }
                }
                Hairline()
            }
            TextButton(actions.attach, Modifier.fillMaxWidth().padding(4.dp)) { Text("Attach a PDF, picture or document") }
        }
        SectionTitle("Assignments in ${lesson.subject}")
        Panel {
            for (item in homework) {
                DeadlineRow(item, today, usesNepaliDates()) { actions.homework(item) }
                Hairline()
            }
            TextButton({ actions.homework(null) }, Modifier.fillMaxWidth().padding(4.dp)) { Text("Add an assignment") }
        }
        SectionTitle("Share with classmates")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SideButton("QR code", Modifier.weight(1f), actions.code)
            SideButton("Send", Modifier.weight(1f), actions.send)
        }
        Text("The QR code has your notes and the assignments above. Send also includes the files and board photos. Neither has your attendance.",
            style = MaterialTheme.typography.bodySmall, color = quietText)
    }
    removing?.let { file ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this file?", style = MaterialTheme.typography.titleLarge) },
            text = { Text("${file.name} is deleted from SkipWise. The original you picked isn't touched.") },
            confirmButton = { TextButton({ removing = null; actions.removeFile(file) }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } },
        )
    }
}

/** Asks before a scanned lesson is added. */
@Composable
fun SharedLessonDialog(shared: SharedLesson, onDismiss: () -> Unit, onAdd: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Add these notes?", style = MaterialTheme.typography.titleLarge) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Text("${shared.lesson.course}, ${shared.lesson.day.format(lessonDay)}", style = MaterialTheme.typography.titleSmall)
            if (shared.lesson.notes.isNotBlank()) Text(shared.lesson.notes)
            for (item in shared.homework) Text("Assignment: ${item.title}, ${item.day.short(usesNepaliDates())}")
        }
    },
    confirmButton = { TextButton(onAdd) { Text("Add") } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)
