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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.graphics.Color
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
}

private val Green = Color(0xFF1F4D3A)
private val Mint = Color(0xFF9BD4B5)

@Composable
fun SkipWiseTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Mint, onPrimary = Color(0xFF07281A), secondaryContainer = Color(0xFF2C4A3B),
        onSecondaryContainer = Color(0xFFD5EBDD), background = Color(0xFF121613), surface = Color(0xFF121613),
        surfaceContainerHighest = Color(0xFF222823), error = Color(0xFFFFB4A3),
    ) else lightColorScheme(
        primary = Green, onPrimary = Color.White, secondaryContainer = Color(0xFFCFE3D6),
        onSecondaryContainer = Color(0xFF0D2A1D), background = Color(0xFFFAF8F2), surface = Color(0xFFFAF8F2),
        surfaceContainerHighest = Color(0xFFEDEAE0), error = Color(0xFFA6321B),
    ),
    content = content,
)

@Composable
fun App(vm: RoutineViewModel) {
    val routine = vm.routine.collectAsStateWithLifecycle().value
    val now by produceState(LocalDateTime.now()) {
        while (true) { delay(20_000); value = LocalDateTime.now() }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val pickIcs = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importIcs) }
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
    val importing = ImportActions(
        ics = { pickIcs.launch(arrayOf("*/*")) }, // file managers label .ics files inconsistently
        photo = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        byHand = { vm.drafts = routine?.slots.orEmpty() },
        scan = {
            GmsBarcodeScanning.getClient(context,
                GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
                .startScan()
                .addOnSuccessListener { vm.useCode(it.rawValue.orEmpty()) }
                .addOnFailureListener {
                    vm.message = "The scanner couldn't start. It comes with Google Play services and needs internet the first time."
                }
        },
    )
    var code by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<Bitmap?>(null) }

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
        else -> Scaffold(topBar = {
            ScrollableTabRow(tab, Modifier.statusBarsPadding(), edgePadding = 0.dp) {
                listOfNotNull("Today", "Plan", "Attendance", "Routine", "Photos".takeIf { boardsSupported }).forEachIndexed { i, title ->
                    Tab(tab == i, { tab = i }, text = { Text(title) })
                }
            }
        }) { padding ->
            Box(Modifier.padding(padding)) {
                when (tab) {
                    0 -> TodayScreen(routine, now, vm::mark, takePhoto.takeIf { boardsSupported }, vm.travel)
                    1 -> PlanScreen(routine, now.toLocalDate(), vm.name, vm.travel, vm.friends, PlanActions(
                        setName = vm::rename, setTravel = vm::changeTravel, scan = importing.scan, removeFriend = vm::removeFriend,
                        showCode = { code = ShareCode.write(routine.student(vm.name, now.toLocalDate()), withAttendance = true) },
                        report = { report = reportCard(routine.weekReport(now.toLocalDate())) },
                    ))
                    2 -> AttendanceScreen(routine, vm::setBaseline, vm::setMinPercent)
                    3 -> RoutineScreen(routine.slots, importing) {
                        code = ShareCode.write(routine.student("", now.toLocalDate()), withAttendance = false)
                    }
                    else -> {
                        // On every return, since photos can be deleted in the gallery
                        LifecycleResumeEffect(Unit) { vm.loadPhotos(); onPauseOrDispose {} }
                        PhotosScreen(vm.photos, vm.boardTexts, routine.courses, openPhoto, vm::movePhoto)
                    }
                }
            }
        }
    }

    code?.let { text ->
        val picture = remember(text) { qrBitmap(text) }
        if (picture == null) {
            code = null
            vm.message = "This routine is too long for one QR code."
        } else PictureDialog(picture, "QR code", "Scan this with SkipWise on another phone.", null) { code = null }
    }
    report?.let { card ->
        PictureDialog(card, "Weekly damage report", null, onShare = { shareReport(context, card) }) { report = null }
    }

    vm.message?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.message = null },
            confirmButton = { TextButton({ vm.message = null }) { Text("OK") } },
            text = { Text(message) },
        )
    }
}
