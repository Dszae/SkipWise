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
import androidx.compose.foundation.layout.size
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
    Photos("Photos", R.drawable.ic_photos),
}
private val tabs = Screen.entries.filter { it != Screen.Photos || boardsSupported }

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
    val openPhoto: (BoardPhoto) -> Unit = { photo ->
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
        byHand = { vm.drafts = routine?.slots.orEmpty() },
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

    val drafts = vm.drafts
    when {
        routine == null || vm.busy -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        drafts != null -> ReviewScreen(
            drafts, onChange = { vm.drafts = it }, onCancel = { vm.drafts = null },
            onSave = {
                vm.saveDrafts()
                tab = 0
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
        )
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
            val deadline = routine.deadlines.find { it.id == deadlineId } ?: Deadline(title = "", date = today.toEpochDay())
            DeadlineScreen(deadline, routine.slots.map { it.subject }.distinct().sorted(), today, usesNepaliDates(), { deadlineId = null },
                onSave = { vm.saveDeadline(it); deadlineId = null }, onRemove = { vm.removeDeadline(deadline); deadlineId = null })
        }
        else -> {
            val ready = vm.update
            if (vm.updateAlert && ready != null) UpdateAlert(ready.version, vm::answerAlert) {
                vm.answerAlert()
                tab = 0 // where the progress shows
                vm.installUpdate()
            }
            Scaffold(bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    for (item in tabs) NavigationBarItem(
                        selected = tab == item.ordinal, onClick = { tab = item.ordinal },
                        icon = { Icon(painterResource(item.icon), null, Modifier.size(22.dp)) },
                        label = { Text(item.title, maxLines = 1, softWrap = false) },
                    )
                }
            }) { padding ->
                Crossfade(tab, Modifier.padding(padding), tween(160), label = "tab") { shown ->
                    when (Screen.entries[shown]) {
                        Screen.Today -> TodayScreen(routine, now, vm::mark, takePhoto.takeIf { boardsSupported }, vm.travel, { about = true }, vm::setMarks,
                            onDeadline = { deadlineId = it.id }) {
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
                        Screen.Attendance -> AttendanceScreen(routine, vm::setBaseline, vm::setMinPercent)
                        Screen.Routine -> RoutineScreen(routine.slots, importing) {
                            code = "Class routine" to ShareCode.write(routine.student("", now.toLocalDate()), withAttendance = false)
                        }
                        Screen.Photos -> {
                            // On every return, since photos can be deleted in the gallery
                            LifecycleResumeEffect(Unit) { vm.loadPhotos(); onPauseOrDispose {} }
                            PhotosScreen(vm.photos, vm.boardTexts, routine.courses, openPhoto, vm::deletePhoto, vm::movePhoto)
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
            vm.message = "This routine is too long for one QR code."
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
