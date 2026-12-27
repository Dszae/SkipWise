package app.skipwise

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Routine(
    val slots: List<Slot> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val baselines: List<Baseline> = emptyList(),
    val minPercent: Int = DEFAULT_MIN_PERCENT,
) {
    val courses get() = slots.map { it.course }.distinct().sorted()
    fun tally(course: String) = tally(course, marks, baselines)
    fun statusOf(slot: Slot, date: LocalDate) =
        marks.find { it.course == slot.course && it.date == date.toEpochDay() && it.start == slot.start }?.status

    /** The class running now, or the one that ended in the last 15 minutes. */
    fun classAt(now: LocalDateTime): Slot? {
        val minute = now.hour * 60 + now.minute
        val today = slots.filter { it.isOn(now.toLocalDate()) && statusOf(it, now.toLocalDate()) != Status.CANCELLED }
        return today.filter { minute in it.start until it.end }.maxByOrNull { it.start }
            ?: today.filter { minute - it.end in 0..15 }.maxByOrNull { it.end }
    }
}

class RoutineViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = RoutineDb.get(app).dao()
    private val minPercent = MutableStateFlow(app.minPercent())

    /** Null until the database has loaded, so the empty screen doesn't flash. */
    val routine = combine(dao.slots(), dao.marks(), dao.baselines(), minPercent, ::Routine)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Classes being checked before they replace the saved routine. */
    var drafts by mutableStateOf<List<Slot>?>(null)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    private val boards = if (boardsSupported) Boards(app) else null
    var photos by mutableStateOf<List<BoardPhoto>>(emptyList())
        private set

    init { viewModelScope.launch { Reminders.schedule(app) } }

    fun importIcs(uri: Uri) = import("That file has no classes I can read. Pick the .ics file from your college.") {
        val text = app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        Ics.parse(text)
    }

    fun importPhoto(uri: Uri) = import(
        "I couldn't find the days and class times in that photo. Try a straight, sharp photo of the whole table.") {
        val text = suspendCancellableCoroutine<Text> { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(InputImage.fromFilePath(app, uri))
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
                .addOnCompleteListener { recognizer.close() }
        }
        Grid.parse(text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { Word(line.text, it.centerX(), it.centerY()) }
        })
    }

    private fun import(failure: String, read: suspend () -> List<Slot>) {
        viewModelScope.launch {
            busy = true
            try {
                val found = withContext(Dispatchers.IO) { read() }
                if (found.isEmpty()) message = failure else drafts = found
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = failure
            } finally {
                busy = false
            }
        }
    }

    fun saveDrafts() {
        val slots = drafts ?: return
        viewModelScope.launch {
            dao.replaceSlots(slots)
            drafts = null
            Reminders.schedule(app)
        }
    }

    /** Null clears the mark. */
    fun mark(slots: List<Slot>, date: LocalDate, status: Status?) {
        val marks = slots.map { Mark(it.course, date.toEpochDay(), it.start, status ?: Status.WENT) }
        viewModelScope.launch { if (status == null) marks.forEach { dao.unmark(it) } else dao.mark(marks) }
    }

    fun loadPhotos() {
        viewModelScope.launch { photos = withContext(Dispatchers.IO) { boards?.all().orEmpty() } }
    }

    /** Where the camera should save, or null (with a message) when the gallery refuses. */
    fun newPhoto(course: String): Uri? {
        val uri = runCatching { boards?.create(course, LocalDateTime.now()) }.getOrNull()
        if (uri == null) message = "Your phone's gallery wouldn't save a new photo. Check that there's free storage."
        return uri
    }

    fun finishPhoto(uri: Uri, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            if (withContext(Dispatchers.IO) { boards!!.keepIfTaken(uri) }) onSaved()
            loadPhotos()
        }
    }

    fun movePhoto(photo: BoardPhoto, course: String) {
        viewModelScope.launch {
            val moved = withContext(Dispatchers.IO) { runCatching { boards!!.move(photo, course) }.isSuccess }
            if (!moved) message = "That photo couldn't be moved."
            loadPhotos()
        }
    }

    fun setBaseline(baseline: Baseline) { viewModelScope.launch { dao.setBaseline(baseline) } }

    fun setMinPercent(value: Int) {
        app.prefs().edit { putInt("minPercent", value) }
        minPercent.value = value
    }
}
