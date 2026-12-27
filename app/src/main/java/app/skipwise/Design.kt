package app.skipwise

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The one rich surface on a screen: board green with chalk and gold, the same in light and dark. */
object Board {
    val background = Color(0xFF1F4D3A)
    val chalk = Color(0xFFF3F1EA)
    val quiet = Color(0xFFB9CCC2)
    val gold = Color(0xFFF2B441)
}

private val light = lightColorScheme(
    primary = Board.background, onPrimary = Color.White,
    primaryContainer = Color(0xFFE3ECE7), onPrimaryContainer = Color(0xFF14352A),
    secondaryContainer = Color(0xFFE3ECE7), onSecondaryContainer = Color(0xFF14352A),
    background = Color(0xFFF6F6F5), onBackground = Color(0xFF17191A),
    surface = Color(0xFFF6F6F5), onSurface = Color(0xFF17191A), onSurfaceVariant = Color(0xFF5D6163),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFEBECEB),
    outline = Color(0xFF8B8F91), outlineVariant = Color(0xFFE2E3E2), error = Color(0xFFB0341F),
)
private val dark = darkColorScheme(
    primary = Color(0xFF93CDB0), onPrimary = Color(0xFF0B2A1D),
    primaryContainer = Color(0xFF24332C), onPrimaryContainer = Color(0xFFCFE6DA),
    secondaryContainer = Color(0xFF24332C), onSecondaryContainer = Color(0xFFCFE6DA),
    background = Color(0xFF111213), onBackground = Color(0xFFECEDEC),
    surface = Color(0xFF111213), onSurface = Color(0xFFECEDEC), onSurfaceVariant = Color(0xFFA5A9AA),
    surfaceContainerLowest = Color(0xFF1A1B1D), surfaceContainerLow = Color(0xFF1A1B1D), surfaceContainer = Color(0xFF1A1B1D),
    surfaceContainerHigh = Color(0xFF202224), surfaceContainerHighest = Color(0xFF2A2C2E),
    outline = Color(0xFF777B7D), outlineVariant = Color(0xFF2C2E30), error = Color(0xFFF0907C),
)

private const val TABULAR = "tnum"
private val type = Typography(
    displayLarge = TextStyle(fontSize = 88.sp, lineHeight = 88.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.04).em, fontFeatureSettings = TABULAR),
    displayMedium = TextStyle(fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.03).em, fontFeatureSettings = TABULAR),
    displaySmall = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.02).em),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em, fontFeatureSettings = TABULAR),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontFeatureSettings = TABULAR),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = TABULAR),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun SkipWiseTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) dark else light,
    typography = type,
    shapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)),
    content = content,
)

val quietText: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun ScreenTitle(text: String, note: String? = null) = Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(4.dp)) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = quietText)
}

@Composable
fun SectionTitle(text: String) = Text(text, Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

/** Quiet surface that groups rows. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Surface(
    modifier.fillMaxWidth(), MaterialTheme.shapes.medium, MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) { Column(content = content) }

@Composable
fun BoardPanel(content: @Composable ColumnScope.() -> Unit) = Surface(
    Modifier.fillMaxWidth(), MaterialTheme.shapes.large, Board.background, Board.chalk,
) { Column(Modifier.padding(20.dp), content = content) }

@Composable
fun Hairline() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 48.dp), enabled, MaterialTheme.shapes.small) { Text(text) }

@Composable
fun SideButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = OutlinedButton(
    onClick, modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.small,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Text(text) }

@Composable
fun IconAction(icon: Int, label: String, onClick: () -> Unit) =
    IconButton(onClick) { Icon(painterResource(icon), label, Modifier.size(20.dp)) }

/** Went, Skipped, Cancelled as one control. Tapping the chosen one clears it. */
@Composable
fun MarkControl(status: Status?, onBoard: Boolean, onMark: (Status?) -> Unit) {
    val track = if (onBoard) Color.White.copy(alpha = .08f) else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .6f)
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).semantics { contentDescription = "Attendance" }) {
        Surface(color = track) {
            Row(Modifier.padding(4.dp), Arrangement.spacedBy(4.dp)) {
                for (option in Status.entries) {
                    val chosen = status == option
                    Surface(
                        Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).selectable(chosen, role = Role.RadioButton) { onMark(if (chosen) null else option) },
                        color = when { !chosen -> Color.Transparent; onBoard -> Board.chalk; else -> MaterialTheme.colorScheme.primary },
                        contentColor = when {
                            chosen && onBoard -> Board.background
                            chosen -> MaterialTheme.colorScheme.onPrimary
                            onBoard -> Board.chalk
                            else -> quietText
                        },
                    ) {
                        Box(Modifier.height(44.dp), Alignment.Center) { Text(option.label, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
        }
    }
}

/** The signature: recent classes as pen marks in a register. A tick for went, a cross for skipped, a dash for cancelled. */
@Composable
fun Register(marks: List<Status>, color: Color, modifier: Modifier = Modifier) {
    if (marks.isEmpty()) return
    val said = "Last ${marks.size}: went to ${marks.count { it == Status.WENT }}, skipped ${marks.count { it == Status.SKIPPED }}"
    Canvas(modifier.size((marks.size * 18).dp, 16.dp).semantics { contentDescription = said }) {
        marks.forEachIndexed { i, status -> penMark(status, Offset(i * 18.dp.toPx(), 0f), 14.dp.toPx(), color, 1.75.dp.toPx()) }
    }
}

fun DrawScope.penMark(status: Status, at: Offset, size: Float, color: Color, width: Float) {
    fun point(x: Float, y: Float) = Offset(at.x + x * size, at.y + y * size)
    fun line(alpha: Float, points: List<Offset>) = drawPath(Path().apply {
        moveTo(points[0].x, points[0].y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
    }, color.copy(alpha = alpha), style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    when (status) {
        Status.WENT -> line(1f, listOf(point(.1f, .58f), point(.36f, .86f), point(.92f, .16f)))
        Status.SKIPPED -> { line(.6f, listOf(point(.18f, .2f), point(.8f, .84f))); line(.6f, listOf(point(.8f, .2f), point(.18f, .84f))) }
        Status.CANCELLED -> line(.35f, listOf(point(.2f, .52f), point(.8f, .52f)))
    }
}

/** Attendance as a bar, with a notch where the college's limit is. */
@Composable
fun LimitBar(percent: Int, min: Int) {
    val fill = if (percent >= min) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val notch = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val bar = 4.dp.toPx()
        val top = (size.height - bar) / 2
        drawRoundRect(track, Offset(0f, top), Size(size.width, bar), CornerRadius(bar))
        if (percent > 0) drawRoundRect(fill, Offset(0f, top), Size(size.width * percent / 100, bar), CornerRadius(bar))
        drawLine(notch, Offset(size.width * min / 100, 0f), Offset(size.width * min / 100, size.height), 1.5.dp.toPx(), StrokeCap.Round)
    }
}
