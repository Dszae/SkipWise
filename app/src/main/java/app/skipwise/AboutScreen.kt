package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

private const val REPO = "https://github.com/Dszae/SkipWise"

@Composable
fun AboutScreen(version: String, updateReady: Boolean, onBack: () -> Unit, onCheck: () -> Unit, onOpen: (String) -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(screenPadding), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.offset(x = (-12).dp)) { IconAction(R.drawable.ic_back, "Back", onBack) }
        ScreenTitle("SkipWise", "Version $version")
        Panel {
            LinkRow(if (updateReady) "An update is ready on Today" else "Check for updates", onClick = if (updateReady) onBack else onCheck)
        }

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
            LinkRow("Report a problem") { onOpen("$REPO/issues") }
            Hairline()
            LinkRow("What's new") { onOpen("$REPO/releases") }
            Hairline()
            LinkRow("Source code, MIT licence") { onOpen(REPO) }
        }
        Text("Your routine and attendance stay on this phone. SkipWise goes online only to get updates from GitHub. " +
            "Your college's own attendance record is the one that counts.",
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = quietText)
    }
}

@Composable
private fun LinkRow(text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    Icon(painterResource(R.drawable.ic_next), null, Modifier.size(18.dp), tint = quietText)
}

@Composable
fun UpdateBanner(version: String, progress: Int?, onUpdate: () -> Unit) = Panel {
    Row(Modifier.padding(16.dp, 8.dp, 8.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (progress == null) "SkipWise $version is ready" else "Downloading, $progress%", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        TextButton(onUpdate, enabled = progress == null) { Text("Update") }
    }
}
