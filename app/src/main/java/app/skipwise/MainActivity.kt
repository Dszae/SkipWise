package app.skipwise

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.delay
import java.time.LocalDateTime

class MainActivity : ComponentActivity() {
    private val vm: RoutineViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SkipWiseTheme { Surface(Modifier.fillMaxSize()) { App(vm) } } }
    }

    override fun onStart() {
        super.onStart()
        vm.opened()
    }
}

enum class Screen(val title: String, val icon: Int) {
    Today("Today", R.drawable.ic_today),
    Plan("Plan", R.drawable.ic_plan),
    Attendance("Attendance", R.drawable.ic_attendance),
    Routine("Routine", R.drawable.ic_routine),
    Notes("Notes", R.drawable.ic_notes),
}

@Composable
fun App(vm: RoutineViewModel) {
    val routine = vm.routine.collectAsStateWithLifecycle().value
    val now by produceState(LocalDateTime.now()) {
        while (true) { delay(20_000); value = LocalDateTime.now() }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var about by rememberSaveable { mutableStateOf(false) }

    val pickIcs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importIcs) }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openBackup) }
    val makeBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::saveBackup) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::importPhoto) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val context = LocalContext.current
    // Saved, because Android may close the app while the camera is open
    var shooting by rememberSaveable { mutableStateOf<Uri?>(null) }
    var shootingFor by rememberSaveable { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) {
        shooting?.let { uri ->
            vm.finishPhoto(uri) { Toast.makeText(context, "Saved to $shootingFor", Toast.LENGTH_SHORT).show() }
        }
        shooting = null
    }
    val takePhoto: (String) -> Unit = { course ->
        vm.newPhoto(course)?.let { uri ->
            shooting = uri
            shootingFor = course
            try {
                camera.launch(uri)
            } catch (e: ActivityNotFoundException) {
                shooting = null
                vm.finishPhoto(uri)
                vm.message = "This phone has no camera app to open."
            }
        }
    }
    val openInGallery: (BoardPhoto) -> Unit = { photo ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(photo.uri, "image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            vm.message = "This phone has no gallery app to open."
        }
    }
    var scanning by rememberSaveable { mutableStateOf(false) }
    val pickCode = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::scanPicture) }
    val importing = ImportActions(
        ics = { pickIcs.launch(arrayOf("*/*")) }, // file managers label .ics files inconsistently
        photo = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        byHand = { vm.review(routine?.slots.orEmpty(), imported = false) },
        scan = { scanning = true },
        restore = { pickBackup.launch(arrayOf("*/*")) },
    )
    val scanWithCamera: () -> Unit = {
        GmsBarcodeScanning.getClient(context,
            GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
            .startScan()
            .addOnSuccessListener { vm.useCode(it.rawValue.orEmpty()) }
            .addOnFailureListener {
                vm.message = "The scanner couldn't start. It comes with Google Play services and needs internet the first time."
            }
    }
    var code by remember { mutableStateOf<Pair<String, String>?>(null) } // title and text
    var report by remember { mutableStateOf<Bitmap?>(null) }

    var deadlineId by rememberSaveable { mutableStateOf<Int?>(null) } // the one being edited, 0 for a new one

    var homeworkFor by rememberSaveable { mutableStateOf<String?>(null) } // the subject a new assignment starts with
    var course by rememberSaveable { mutableStateOf<String?>(null) }
    var lessonKey by rememberSaveable { mutableStateOf<Triple<String, Long, Int>?>(null) }
    var board by rememberSaveable { mutableStateOf<String?>(null) }
    var revising by rememberSaveable { mutableStateOf<String?>(null) }
    var activity by rememberSaveable { mutableStateOf(false) }
    var boardsShown by rememberSaveable { mutableStateOf(false) }
    var comparing by rememberSaveable { mutableStateOf(false) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        lessonKey?.let { key -> if (uris.isNotEmpty()) vm.attach(Lesson(key.first, key.second, key.third), uris) }
    }

    val drafts = vm.drafts
    val saveRoutine: (List<Slot>) -> Unit = {
        vm.saveRoutine(it)
        tab = 0
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(drafts == null) { if (drafts == null) comparing = false }
    // Android can close the app while the files or camera are open, so these can't wait for the Notes tab
    LaunchedEffect(Unit) { vm.loadPhotos(); vm.loadFiles() }
    val photo = board?.let { name -> vm.photos.find { it.name == name } }
    when {
        routine == null || vm.busy -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        drafts != null && comparing -> ChangesScreen(routine.slots, drafts, usesNepaliDates(), { comparing = false }, saveRoutine)
        drafts != null -> {
            val compare = vm.imported && routine.slots.isNotEmpty()
            ReviewScreen(drafts, if (compare) "See what changes" else "Save routine", onChange = vm::changeDrafts, onCancel = { vm.review(null, imported = false) },
                onSave = { if (compare) comparing = true else saveRoutine(drafts) })
        }
        routine.slots.isEmpty() -> WelcomeScreen(importing)
        about -> AboutScreen(vm.version, vm.update != null, { about = false }, { vm.checkForUpdate() },
            { makeBackup.launch("SkipWise backup ${now.toLocalDate()}.json") }, importing.restore, vm.sending, vm::report) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)))
            } catch (e: ActivityNotFoundException) {
                vm.message = "This phone has no browser to open that."
            }
        }
        deadlineId != null -> {
            val today = now.toLocalDate()
            val deadline = routine.deadlines.find { it.id == deadlineId } ?: Deadline(title = "", subject = homeworkFor.orEmpty(), date = today.toEpochDay(), exam = homeworkFor == null)
            DeadlineScreen(deadline, routine.slots.map { it.subject }.distinct().sorted(), today, usesNepaliDates(), { deadlineId = null; homeworkFor = null },
                onSave = { vm.saveDeadline(it); deadlineId = null; homeworkFor = null }, onRemove = { vm.removeDeadline(deadline); deadlineId = null })
        }
        photo != null -> BoardScreen(photo, vm.boardTexts[photo.name], vm.photos.flatMap { it.tags }.distinct().sorted(),
            { vm.correctBoard(photo, it) }, { vm.tagPhoto(photo, it) }, { openInGallery(photo) }) { board = null }
        revising != null -> revising?.let { subject ->
            RevisionScreen(subject, remember(subject, routine.lessons, vm.photos, vm.boardTexts) { cardsFor(subject, routine.lessons, vm.photos, vm.boardTexts) },
                { minutes ->
                    vm.addSession(Session(date = now.toLocalDate().toEpochDay(), kind = Activity.REVISION, subject = subjectOf(subject), minutes = minutes))
                    Toast.makeText(context, "Added ${minutes.asDuration()} of revision", Toast.LENGTH_SHORT).show()
                }) { revising = null }
        }
        lessonKey != null -> lessonKey?.let { key ->
            val today = now.toLocalDate()
            val lesson = routine.lesson(key)
            val files = vm.files[Materials.folderName(lesson)].orEmpty()
            val photos = vm.photos.of(lesson)
            val homework = routine.upcoming(today).filter { !it.exam && it.subject == lesson.subject }
            LessonScreen(lesson, routine.marks.any { it.course == key.first && it.date == key.second && it.start == key.third && it.status == Status.SKIPPED },
                files, photos, homework, today, LessonActions(
                    save = vm::saveLesson, attach = { pickFiles.launch(arrayOf("*/*")) },
                    openFile = {
                        try {
                            Materials.open(context, it)
                        } catch (e: ActivityNotFoundException) {
                            vm.message = "This phone has no app that opens ${it.name}."
                        }
                    },
                    removeFile = vm::removeFile, openPhoto = { board = it.name },
                    homework = { deadlineId = it?.id ?: 0; homeworkFor = if (it == null) lesson.subject else null },
                    code = { code = "${lesson.course}, ${lesson.day.short(false)}" to ShareCode.writeLesson(SharedLesson(lesson, homework)) },
                    send = { shareLesson(context, lesson, files, photos) },
                )) { lessonKey = null }
        }
        course != null -> course?.let { CourseScreen(it, routine, now.toLocalDate(), vm::setBaseline) { course = null } }
        activity -> ActivityScreen(routine, now.toLocalDate(), vm.activities,
            ActivityActions(vm::chooseActivities, vm::addSession, vm::removeSession) { vm.saveDeadline(it.copy(done = 0)) }) { activity = false }
        else -> {
            val ready = vm.update
            if (vm.updateAlert && ready != null) UpdateAlert(ready.version, vm::answerAlert) {
                vm.answerAlert()
                tab = 0 // where the progress shows
                vm.installUpdate()
            }
            Scaffold(bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    for (item in Screen.entries) NavigationBarItem(
                        selected = tab == item.ordinal, onClick = { tab = item.ordinal },
                        icon = { Icon(painterResource(item.icon), null, Modifier.size(22.dp)) },
                        label = { Text(item.title, maxLines = 1, softWrap = false) },
                    )
                }
            }) { padding ->
                Crossfade(tab, Modifier.padding(padding), tween(160), label = "tab") { shown ->
                    when (Screen.entries[shown]) {
                        Screen.Today -> TodayScreen(routine, now, vm::mark, takePhoto.takeIf { boardsSupported }, vm.travel, { about = true }, vm::setMarks,
                            onDeadline = { deadlineId = it.id }, onCatchUp = { boardsShown = false; tab = Screen.Notes.ordinal }, onActivity = { activity = true }) {
                            // On every return, as this is changed in the phone's settings
                            LifecycleResumeEffect(Unit) { vm.checkReminders(); onPauseOrDispose {} }
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                vm.update?.let { UpdateBanner(it.version, vm.updateProgress, vm::installUpdate) }
                                vm.reminderProblem?.let { problem ->
                                    ReminderBanner(problem, vm::dismissReminderProblem) {
                                        try {
                                            context.startActivity(Reminders.fix(context, problem))
                                        } catch (e: ActivityNotFoundException) {
                                            vm.message = "Open your phone's settings, find SkipWise under Apps, and allow notifications and background activity."
                                        }
                                        if (problem != ReminderProblem.OFF) vm.dismissReminderProblem()
                                    }
                                }
                            }
                        }
                        Screen.Plan -> PlanScreen(routine, now.toLocalDate(), vm.name, vm.travel, vm.friends, PlanActions(
                            setName = vm::rename, setTravel = vm::changeTravel, scan = importing.scan, removeFriend = vm::removeFriend,
                            showCode = { code = "${vm.name.trim()}'s attendance" to ShareCode.write(routine.student(vm.name, now.toLocalDate()), withAttendance = true) },
                            report = { report = reportCard(routine.weekReport(now.toLocalDate())) },
                            deadline = { deadlineId = it?.id ?: 0 },
                        ))
                        Screen.Attendance -> AttendanceScreen(routine, { course = it }, vm::setMinPercent)
                        Screen.Routine -> RoutineScreen(routine.slots, importing) {
                            code = "Class routine" to ShareCode.write(routine.student("", now.toLocalDate()), withAttendance = false)
                        }
                        Screen.Notes -> Column {
                            // On every return, since photos can be deleted in the gallery
                            LifecycleResumeEffect(Unit) { vm.loadPhotos(); onPauseOrDispose {} }
                            Column(Modifier.padding(20.dp, 16.dp, 20.dp, 0.dp)) {
                                ScreenTitle("Notes")
                                if (boardsSupported) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(!boardsShown, { boardsShown = false }, { Text("Classes") })
                                    FilterChip(boardsShown, { boardsShown = true }, { Text("Board photos") })
                                }
                            }
                            if (boardsShown) PhotosScreen(vm.photos, vm.boardTexts, routine.courses, { board = it.name }, vm::deletePhoto, vm::movePhoto)
                            else LecturesScreen(routine, now.toLocalDate(), vm.files, vm.photos, vm.boardTexts, { revising = it }, importing.scan) { lessonKey = it.key }
                        }
                    }
                }
            }
        }
    }

    val saved = { Toast.makeText(context, "Saved to your gallery", Toast.LENGTH_SHORT).show() }
    code?.let { (title, text) ->
        val picture = remember(title, text) { qrCard(text, title) }
        if (picture == null) {
            code = null
            vm.message = "That's too much for one QR code."
        } else PictureDialog(picture, "QR code, $title", "Friends can scan this from your screen or from a picture you send.",
            onShare = { shareImage(context, picture, "skipwise-code") },
            onSave = { vm.savePicture(picture, "SkipWise code", saved) }.takeIf { boardsSupported }) { code = null }
    }
    report?.let { card ->
        PictureDialog(card, "Weekly damage report", null, onShare = { shareImage(context, card, "skipwise-week") },
            onSave = { vm.savePicture(card, "SkipWise week", saved) }.takeIf { boardsSupported }) { report = null }
    }

    if (scanning) ChoiceDialog("Scan a code", listOf("Use the camera", "Choose a picture"), { scanning = false }) {
        scanning = false
        if (it == 0) scanWithCamera() else pickCode.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    vm.incoming?.let { SharedLessonDialog(it, { vm.incoming = null }, vm::addIncoming) }

    vm.restoring?.let { backup ->
        RestoreDialog(backup, replaces = routine?.slots?.isNotEmpty() == true, { vm.restoring = null }) {
            vm.restore()
            // A fresh install hasn't been allowed to send reminders yet
            if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    vm.message?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.message = null },
            confirmButton = { TextButton({ vm.message = null }) { Text("OK") } },
            text = { Text(message) },
        )
    }
}
