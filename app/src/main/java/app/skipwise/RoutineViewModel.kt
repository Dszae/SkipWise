package app.skipwise

import android.app.Application
import android.content.Context
import android.database.SQLException
import android.graphics.Bitmap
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Routine(
    val slots: List<Slot> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val baselines: List<Baseline> = emptyList(),
    val minPercent: Int = DEFAULT_MIN_PERCENT,
    val deadlines: List<Deadline> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val sessions: List<Session> = emptyList(),
) {
    val courses get() = slots.map { it.course }.distinct().sorted()
    fun tally(course: String) = tally(course, marks, baselines)
    fun statusOf(slot: Slot, date: LocalDate) =
        marks.find { it.course == slot.course && it.date == date.toEpochDay() && it.start == slot.start }?.status

    /** The class running now, or else the last one that ended today, or the first one still to come. */
    fun classAt(now: LocalDateTime): Slot? {
        val minute = now.hour * 60 + now.minute
        val today = slots.filter { it.isOn(now.toLocalDate()) && statusOf(it, now.toLocalDate()) != Status.CANCELLED }
        return today.filter { minute in it.start until it.end }.maxByOrNull { it.start }
            ?: today.filter { it.end <= minute }.maxByOrNull { it.end }
            ?: today.minByOrNull { it.start }
    }
}

class RoutineViewModel(private val app: Application) : AndroidViewModel(app) {
    private val dao = RoutineDb.get(app).dao()
    private val minPercent = MutableStateFlow(app.minPercent())

    private val changes = combine(
        combine(dao.slots(), dao.marks(), dao.baselines(), minPercent, dao.deadlines()) { slots, marks, baselines, min, deadlines -> Routine(slots, marks, baselines, min, deadlines) },
        dao.lessons(), dao.sessions(),
    ) { routine, lessons, sessions -> routine.copy(lessons = lessons, sessions = sessions) }

    /** Null until the database has loaded, so the empty screen doesn't flash. */
    val routine = changes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Classes being checked before they replace the saved routine. */
    var drafts by mutableStateOf<List<Slot>?>(null)
        private set
    /** Whether the drafts came from somewhere else, so they're compared with the saved routine first. */
    var imported by mutableStateOf(false)
        private set

    fun review(slots: List<Slot>?, imported: Boolean) {
        drafts = slots
        this.imported = imported
    }

    fun changeDrafts(slots: List<Slot>) { drafts = slots }

    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    private val boards = if (boardsSupported) Boards(app) else null
    var photos by mutableStateOf<List<BoardPhoto>>(emptyList())
        private set
    var boardTexts by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var reading: Job? = null
    private val boardTags = app.getSharedPreferences("boardTags", Context.MODE_PRIVATE)

    fun tagPhoto(photo: BoardPhoto, tags: Set<String>) {
        boardTags.edit { if (tags.isEmpty()) remove(photo.name) else putStringSet(photo.name, tags) }
        photos = photos.map { if (it.name == photo.name) it.copy(tags = tags) else it }
    }

    /** Replaces the words read from a photo with the user's own. */
    fun correctBoard(photo: BoardPhoto, text: String) {
        app.getSharedPreferences("boardText", Context.MODE_PRIVATE).edit { putString(photo.name, text) }
        boardTexts = boardTexts + (photo.name to text)
    }

    private val materials = Materials(app)
    var files by mutableStateOf<Map<String, List<File>>>(emptyMap())
        private set

    fun loadFiles() { viewModelScope.launch { files = withContext(Dispatchers.IO) { materials.all() } } }

    fun attach(lesson: Lesson, uris: List<Uri>) {
        viewModelScope.launch {
            val problems = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    try {
                        materials.add(lesson, uri)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) { // file apps throw all sorts
                        if (e is BadFile) e.message else "A file couldn't be attached. Check that there's free storage."
                    }
                }.distinct()
            }
            if (problems.isNotEmpty()) message = problems.joinToString("\n\n")
            loadFiles()
        }
    }

    fun removeFile(file: File) {
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { file.delete() }) message = "${file.name} couldn't be removed."
            loadFiles()
        }
    }

    fun saveLesson(lesson: Lesson) { viewModelScope.launch { dao.setLessons(listOf(lesson)) } }

    fun addSession(session: Session) { viewModelScope.launch { dao.setSessions(listOf(session)) } }

    fun removeSession(session: Session) { viewModelScope.launch { dao.removeSession(session) } }

    /** What the user wants on the semester map. */
    var activities by mutableStateOf(app.prefs().getStringSet("activities", null)?.let { names -> Activity.entries.filter { it.name in names }.toSet() } ?: Activity.entries.toSet())
        private set

    fun chooseActivities(chosen: Set<Activity>) {
        app.prefs().edit { putStringSet("activities", chosen.map { it.name }.toSet()) }
        activities = chosen
    }

    private val friendCodes = app.getSharedPreferences("friends", Context.MODE_PRIVATE)
    var friends by mutableStateOf(readFriends())
        private set
    var name by mutableStateOf(app.prefs().getString("name", "")!!)
        private set
    var travel by mutableStateOf(app.prefs().getInt("travel", 0))
        private set

    var update by mutableStateOf(Updates.pending(app))
        private set
    var updateProgress by mutableStateOf<Int?>(null) // percent while downloading
        private set
    val version = Updates.installed(app)

    init {
        viewModelScope.launch { changes.collect { NextClassWidget.refresh(app) } }
        Updates.scheduleChecks(app)
    }

    /** Sets the reminder again each time, because some phones drop it when they stop the app. */
    fun opened() {
        viewModelScope.launch { Reminders.schedule(app); checkReminders() }
        if (Updates.checkIsDue(app)) checkForUpdate(quietly = true)
    }

    var reminderProblem by mutableStateOf<ReminderProblem?>(null)
        private set

    fun checkReminders() { reminderProblem = Reminders.problem(app) }

    fun dismissReminderProblem() {
        Reminders.dismissProblem(app)
        checkReminders()
    }

    var updateAlert by mutableStateOf(update?.let { Updates.shouldAlert(app, it) } == true)
        private set

    fun answerAlert() {
        updateAlert = false
        update?.let { Updates.alerted(app, it) }
    }

    fun checkForUpdate(quietly: Boolean = false) {
        viewModelScope.launch {
            try {
                update = withContext(Dispatchers.IO) { Updates.check(app) }
                updateAlert = update?.let { Updates.shouldAlert(app, it) } == true
                if (!quietly && update == null) message = "You have the newest version."
            } catch (e: IOException) {
                if (!quietly) message = "Couldn't reach GitHub. Check your internet and try again."
            }
        }
    }

    fun installUpdate() {
        val release = update ?: return
        if (updateProgress != null) return
        updateProgress = 0
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val apk = Updates.download(app, release) { percent -> if (percent != updateProgress) updateProgress = percent }
                    Updates.install(app, apk)
                }
            } catch (e: IOException) {
                message = "The update didn't download. Check your internet and storage, then try again."
            } finally {
                updateProgress = null
            }
        }
    }

    fun importIcs(uri: Uri) = import("That file has no classes I can read. Pick the .ics file from your college.") {
        val text = app.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        Ics.parse(text)
    }

    fun importPhoto(uri: Uri) = import(
        "I couldn't find the days and class times in that photo. Try a straight, sharp photo of the whole table.") {
        Grid.parse(readText(uri).textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { Word(line.text, it.centerX(), it.centerY()) }
        })
    }

    private suspend fun readText(uri: Uri) = suspendCancellableCoroutine<Text> { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromFilePath(app, uri))
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
            .addOnCompleteListener { recognizer.close() }
    }

    private fun import(failure: String, read: suspend () -> List<Slot>) {
        viewModelScope.launch {
            busy = true
            try {
                val found = withContext(Dispatchers.IO) { read() }
                if (found.isEmpty()) message = failure else review(found, imported = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = failure
            } finally {
                busy = false
            }
        }
    }

    fun saveRoutine(slots: List<Slot>) {
        viewModelScope.launch {
            dao.replaceSlots(slots)
            drafts = null
            Reminders.schedule(app)
        }
    }

    /** Null clears the mark. */
    fun mark(slots: List<Slot>, date: LocalDate, status: Status?) {
        setMarks(slots.map { Mark(it.course, date.toEpochDay(), it.start, status ?: Status.WENT) }, status != null)
    }

    /** Saves the marks, or removes them. */
    fun setMarks(marks: List<Mark>, keep: Boolean) {
        viewModelScope.launch { if (keep) dao.mark(marks) else dao.unmark(marks) }
    }

    fun loadPhotos() {
        viewModelScope.launch {
            photos = withContext(Dispatchers.IO) { boards?.all().orEmpty().map { it.copy(tags = boardTags.getStringSet(it.name, null).orEmpty().toSet()) } }
            if (reading?.isActive != true) reading = viewModelScope.launch(Dispatchers.IO) { readBoards() }
        }
    }

    /** Reads the words on photos that haven't been read yet, so they can be searched. */
    private suspend fun readBoards() {
        val store = app.getSharedPreferences("boardText", Context.MODE_PRIVATE)
        fun known() = store.all.mapValues { it.value.toString() }
        boardTexts = known()
        val tried = mutableSetOf<String>()
        while (true) {
            val photo = photos.find { it.name !in boardTexts && tried.add(it.name) } ?: break
            val text = try {
                readText(photo.uri).text
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue // tried again next time the photos load
            }
            store.edit { putString(photo.name, text) }
            boardTexts = known()
        }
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

    fun deletePhoto(photo: BoardPhoto) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { runCatching { boards!!.delete(photo) }.isSuccess }
            if (deleted) {
                app.getSharedPreferences("boardText", Context.MODE_PRIVATE).edit { remove(photo.name) }
                boardTags.edit { remove(photo.name) }
            } else message = "SkipWise couldn't delete that photo. Try deleting it in your gallery."
            loadPhotos()
        }
    }

    var sending by mutableStateOf(false)
        private set

    fun report(text: String, email: String, onSent: () -> Unit) {
        if (sending) return
        sending = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { sendReport(text, email, version) }
                onSent()
                message = "Your report is sent. Thank you."
            } catch (e: TooManyReports) {
                message = "Too many reports from this network. Try again in 10 minutes."
            } catch (e: IOException) {
                message = "Your report wasn't sent. Check your internet and try again."
            } finally {
                sending = false
            }
        }
    }

    private fun readFriends() = friendCodes.all.values.mapNotNull { ShareCode.read(it.toString()) }.sortedBy { it.name }

    /** A class from a scanned code, waiting for the user to agree. */
    var incoming by mutableStateOf<SharedLesson?>(null)

    fun addIncoming() {
        val shared = incoming ?: return
        incoming = null
        val routine = routine.value ?: return
        viewModelScope.launch {
            dao.setLessons(listOf(routine.merge(shared.lesson)))
            dao.setDeadlines(shared.homework.filter { new -> routine.deadlines.none { it.title == new.title && it.subject == new.subject && it.date == new.date } })
            Reminders.schedule(app)
            message = "The notes are added. Find them in Notes, under ${shared.lesson.course}."
        }
    }

    /** A code with attendance adds a friend. One without is a routine to import. */
    fun useCode(code: String) {
        val student = ShareCode.read(code)
        val lesson = ShareCode.readLesson(code)
        when {
            lesson != null -> incoming = lesson
            student == null -> message = "That isn't a SkipWise code."
            student.tallies.isEmpty() -> review(student.slots, imported = true)
            student.name.isBlank() -> message = "That code has no name. Ask your friend to type theirs and show it again."
            else -> {
                friendCodes.edit { putString(student.name, code) }
                friends = readFriends()
                message = "${student.name} is added. Plan shows the days you can all skip."
            }
        }
    }

    fun scanPicture(uri: Uri) {
        viewModelScope.launch {
            val code = withContext(Dispatchers.IO) { runCatching { readQr(app, uri) }.getOrNull() }
            if (code != null) useCode(code)
            else message = "I couldn't read a QR code in that picture. Ask your friend to send it again with Share, or crop it to just the code."
        }
    }

    fun savePicture(picture: Bitmap, name: String, onSaved: () -> Unit) {
        if (!boardsSupported) return
        viewModelScope.launch {
            if (withContext(Dispatchers.IO) { saveImage(app, picture, name) }) onSaved()
            else message = "Your phone's gallery wouldn't save the picture. Check that there's free storage."
        }
    }

    fun removeFriend(name: String) {
        friendCodes.edit { remove(name) }
        friends = readFriends()
    }

    fun rename(value: String) {
        app.prefs().edit { putString("name", value) }
        name = value
    }

    fun changeTravel(minutes: Int) {
        app.prefs().edit { putInt("travel", minutes) }
        travel = minutes
    }

    fun saveBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    Backup(LocalDate.now(), dao.slotsNow(), dao.marksNow(), dao.baselinesNow(), app.minPercent(), travel, name,
                        friendCodes.all.values.map { it.toString() }, dao.deadlinesNow(), dao.lessonsNow(), dao.sessionsNow()).save(app, uri)
                }
                message = "Your backup is saved. Keep a copy off this phone, such as in Google Drive or a message to yourself."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // file apps throw all sorts
                message = "The backup wasn't saved. Try another folder."
            }
        }
    }

    /** A backup that's been read and waits for the user to agree. */
    var restoring by mutableStateOf<Backup?>(null)

    fun openBackup(uri: Uri) {
        viewModelScope.launch {
            restoring = withContext(Dispatchers.IO) { runCatching { Backup.load(app, uri) }.getOrNull() }
            if (restoring == null) message = "I couldn't read that file. It isn't a SkipWise backup, it's damaged, or a newer version made it."
        }
    }

    fun restore() {
        val backup = restoring ?: return
        restoring = null
        viewModelScope.launch {
            try {
                dao.restore(backup)
            } catch (e: SQLException) {
                message = "The backup couldn't be restored. Check that there's free storage. Nothing was changed."
                return@launch
            }
            setMinPercent(backup.minPercent)
            changeTravel(backup.travel)
            rename(backup.name)
            friendCodes.edit {
                clear()
                for (code in backup.friends) ShareCode.read(code)?.let { putString(it.name, code) }
            }
            friends = readFriends()
            PublicHolidays.startOver(app)
            Reminders.schedule(app)
            message = "Your backup is restored."
        }
    }

    fun saveDeadline(deadline: Deadline) {
        viewModelScope.launch { dao.setDeadlines(listOf(deadline)); Reminders.schedule(app) }
    }

    fun removeDeadline(deadline: Deadline) {
        viewModelScope.launch { dao.removeDeadline(deadline); Reminders.schedule(app) }
    }

    fun setBaseline(baseline: Baseline) { viewModelScope.launch { dao.setBaseline(baseline) } }

    fun setMinPercent(value: Int) {
        app.prefs().edit { putInt("minPercent", value) }
        minPercent.value = value
    }
}
