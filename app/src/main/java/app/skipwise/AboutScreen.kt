package app.skipwise

import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val REPO = "https://github.com/Dszae/SkipWise"

private val news = listOf(
    "1.14" to listOf(
        "The Photos tab is now Notes. Every class has a page for notes, files, board photos and assignments, and skipped classes wait there until you've caught up",
        "Share a class with a QR code or send it with its files. Your attendance isn't included",
        "Revision sheets and flashcards from the formulas and definitions in your notes and board photos",
        "Correct the words read from a board photo, and add tags and bookmarks",
        "Tap a subject in Attendance to try out missing or attending the classes left",
        "Importing a routine again shows what changed, and you choose what to keep",
        "Semester activity, at the bottom of Today, maps your classes and study time day by day",
        "Mark assignments as done, which stops their reminders",
        "Today tells you when notifications are off or your phone may hold back reminders",
    ),
    "1.13" to listOf(
        "Classes on Nepal's public holidays are cancelled for you, every year, on phones set to Nepal's time. If your college has class anyway, tap Cancelled on Today to put it back",
        "Today names the holiday, including ones only for some places, such as Holi and Indra Jatra. Those don't cancel classes",
        "Today tells you when a class from the last two weeks isn't marked, and takes you to it",
        "Nepali dates no longer stop at 2085",
    ),
    "1.12" to listOf(
        "Exams and assignments, with a countdown on Today and reminders the evening before and that morning. Add them in Plan",
        "Exam days are never suggested for skipping",
        "Nepali dates on Today and in the holiday calendar, on phones set to Nepal's time",
    ),
    "1.11" to listOf(
        "A home screen widget with your next class and skips left. Hold an empty spot on your home screen and tap Widgets to add it",
        "Cancel a holiday of several days at once, at the bottom of Today",
        "A long holiday no longer makes a class look like it's often cancelled",
    ),
    "1.10" to listOf(
        "Save your routine and attendance to a backup file, and restore it on a new phone",
        "QR codes and damage reports you share now say where to get SkipWise",
    ),
    "1.9" to listOf(
        "A proper release build, signed with SkipWise's own key",
    ),
    "1.8" to listOf(
        "A small release to test updating from inside the app. Nothing else has changed",
    ),
    "1.7" to listOf(
        "An alert when you open the app and a new version is out",
        "Board photos pick the subject from your routine all day, with a Change button",
    ),
    "1.6" to listOf(
        "Delete board photos in the app. Hold a photo to see the option",
        "Problem reports are sent straight from the app, with no email app",
    ),
    "1.5" to listOf(
        "Save your QR code to the gallery or send it as a picture",
        "Scan a code from a picture a friend sent you, not only with the camera",
        "Save the damage report to your gallery",
        "What's new and Report a problem open inside the app",
    ),
    "1.4" to listOf(
        "A new look for every screen, in light and dark",
        "Updates install from inside the app",
        "An About screen",
    ),
    "1.3" to listOf(
        "Find the best days to skip, alone or with friends",
        "Warnings for classes that are often cancelled and days with more travel than class",
        "Search the words on your board photos",
        "Share your routine as a QR code",
        "A weekly damage report for your story",
    ),
)

@Composable
fun AboutScreen(version: String, updateReady: Boolean, onBack: () -> Unit, onCheck: () -> Unit, onBackup: () -> Unit, onRestore: () -> Unit, sending: Boolean, onReport: (String, String, () -> Unit) -> Unit, onOpen: (String) -> Unit) {
    var page by rememberSaveable { mutableStateOf("") }
    when (page) {
        "news" -> return WhatsNewScreen { page = "" }
        "report" -> return ReportScreen(version, sending, { page = "" }) { text, email -> onReport(text, email) { page = "" } }
    }
    BackHandler(onBack = onBack)
    Page("SkipWise", "Version $version", onBack) {
        if (BuildConfig.SELF_UPDATE) Panel {
            LinkRow(if (updateReady) "An update is ready on Today" else "Check for updates", onClick = if (updateReady) onBack else onCheck)
        }

        SectionTitle("Backup")
        Panel {
            LinkRow("Save a backup", onBackup)
            Hairline()
            LinkRow("Restore a backup", onRestore)
        }
        Text("One file with your routine, attendance, exams, class notes, study time, settings and friends' codes. Save one before you change phones or reinstall SkipWise. Files attached to classes aren't in it. Board photos stay in your gallery, but SkipWise can't show the old ones after a reinstall.",
            style = MaterialTheme.typography.bodySmall, color = quietText)

        SectionTitle("Developer")
        Panel {
            Column(Modifier.padding(16.dp)) {
                Text("Dipesh Sapkota", style = MaterialTheme.typography.titleLarge)
                Text("Computer engineering student at IOE Thapathali. Designed and built SkipWise.",
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = quietText)
            }
            Hairline()
            LinkRow("Website") { onOpen("https://www.dipeshsapkota7.com.np/") }
            Hairline()
            LinkRow("GitHub") { onOpen("https://github.com/Dszae") }
        }

        SectionTitle("The app")
        Panel {
            LinkRow("What's new") { page = "news" }
            Hairline()
            LinkRow("Report a problem") { page = "report" }
            Hairline()
            LinkRow("Source code, MIT licence") { onOpen(REPO) }
        }
        Text("Your routine and attendance stay on this phone. SkipWise goes online only to ${if (BuildConfig.SELF_UPDATE) "get updates from GitHub and to " else ""}send a problem report when you write one. " +
            "Your college's own attendance record is the one that counts.",
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = quietText)
    }
}

@Composable
fun Page(title: String, note: String?, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(screenPadding), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.offset(x = (-12).dp)) { IconAction(R.drawable.ic_back, "Back", onBack) }
        ScreenTitle(title, note)
        content()
    }

@Composable
private fun WhatsNewScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Page("What's new", null, onBack) {
        for ((version, changes) in news) {
            SectionTitle(version)
            Panel {
                changes.forEachIndexed { i, change ->
                    if (i > 0) Hairline()
                    Text(change, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ReportScreen(version: String, sending: Boolean, onBack: () -> Unit, onSend: (String, String) -> Unit) {
    BackHandler(onBack = onBack)
    var text by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    val emailOk = email.isBlank() || Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    Page("Report a problem", "What went wrong, and what did you tap just before it?", onBack) {
        OutlinedTextField(text, { text = it.take(2000) }, Modifier.fillMaxWidth().semantics { contentDescription = "Your report" },
            minLines = 6, shape = MaterialTheme.shapes.small)
        OutlinedTextField(email, { email = it.take(150) }, Modifier.fillMaxWidth(), label = { Text("Your email, if you'd like a reply") },
            isError = !emailOk, singleLine = true, shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        MainButton(if (sending) "Sending" else "Send report", Modifier.fillMaxWidth(), text.isNotBlank() && emailOk && !sending) {
            onSend(text.trim(), email.trim())
        }
        Text("This goes to the developer through dipeshsapkota7.com.np, with this added: ${phoneDetails(version)}. " +
            "Your routine and attendance aren't included.",
            style = MaterialTheme.typography.bodySmall, color = quietText)
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Icon(painterResource(R.drawable.ic_next), null, Modifier.size(18.dp), tint = quietText)
}

@Composable
fun RestoreDialog(backup: Backup, replaces: Boolean, onDismiss: () -> Unit, onRestore: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Restore this backup?", style = MaterialTheme.typography.titleLarge) },
    text = {
        Text("Saved on ${backup.saved.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH))}. " +
            "Classes a week: ${backup.slots.size}. Marked so far: ${backup.marks.size}." +
            if (replaces) "\n\nIt replaces the routine and attendance in the app now. You can't undo this." else "")
    },
    confirmButton = { TextButton(onRestore) { Text(if (replaces) "Replace" else "Restore") } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
fun UpdateAlert(version: String, onLater: () -> Unit, onUpdate: () -> Unit) = AlertDialog(
    onDismissRequest = onLater,
    title = { Text("SkipWise $version is ready", style = MaterialTheme.typography.titleLarge) },
    text = { Text("It installs from here. Your routine and attendance are kept.") },
    confirmButton = { TextButton(onUpdate) { Text("Update now") } },
    dismissButton = { TextButton(onLater) { Text("Later") } },
)

@Composable
fun UpdateBanner(version: String, progress: Int?, onUpdate: () -> Unit) = Panel {
    Row(Modifier.padding(16.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (progress == null) "SkipWise $version is ready" else "Downloading, $progress%", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(onUpdate, enabled = progress == null) { Text("Update") }
    }
}

@Composable
fun ReminderBanner(problem: ReminderProblem, onLater: () -> Unit, onFix: () -> Unit) = Panel {
    Column(Modifier.padding(16.dp, 12.dp, 8.dp, 4.dp)) {
        Text(problem.text, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.align(Alignment.End)) {
            if (problem != ReminderProblem.OFF) TextButton(onLater) { Text("Not now") }
            TextButton(onFix) { Text(problem.fix) }
        }
    }
}
