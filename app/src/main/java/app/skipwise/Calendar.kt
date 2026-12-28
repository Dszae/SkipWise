package app.skipwise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Nepali colleges announce dates in Bikram Sambat. Nobody else needs them, so it goes by the phone's timezone. */
fun usesNepaliDates() = ZoneId.systemDefault().id in listOf("Asia/Kathmandu", "Asia/Katmandu")

private val dayMonth = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)
private val monthYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val spoken = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)

/** Like "28 December", or "13 Poush" where that's what notices use. */
fun LocalDate.short(nepali: Boolean) =
    (if (nepali) NepaliDate.fromAd(this) else null)?.let { "${it.day} ${it.monthName}" } ?: format(dayMonth)

class CalendarMonth(val title: String, val first: LocalDate, val length: Int)

/** The month around [date], in Nepali dates where the app knows them. */
fun monthOf(date: LocalDate, nepali: Boolean): CalendarMonth {
    val bs = if (nepali) NepaliDate.fromAd(date) else null
    return if (bs != null) CalendarMonth("${bs.monthName} ${bs.year}", date.minusDays(bs.day - 1L), bs.monthLength)
    else CalendarMonth(date.format(monthYear), date.withDayOfMonth(1), date.lengthOfMonth())
}

/** A month to pick days from. Nepali months show the English day underneath. */
@Composable
fun DayGrid(from: LocalDate?, to: LocalDate?, start: LocalDate, today: LocalDate, nepali: Boolean, onPick: (LocalDate) -> Unit) {
    var shown by rememberSaveable { mutableLongStateOf(start.toEpochDay()) }
    val month = monthOf(LocalDate.ofEpochDay(shown), nepali)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(month.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconAction(R.drawable.ic_previous, "Previous month") { shown = month.first.toEpochDay() - 1 }
            IconAction(R.drawable.ic_next, "Next month") { shown = month.first.toEpochDay() + month.length }
        }
        Row(Modifier.clearAndSetSemantics {}) {
            for (day in listOf(7, 1, 2, 3, 4, 5, 6)) Text(dayName(day, TextStyle.SHORT), Modifier.weight(1f),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = quietText)
        }
        val before = month.first.dayOfWeek.value % 7
        for (week in 0 until (before + month.length + 6) / 7) Row {
            for (cell in 0..6) {
                val n = week * 7 + cell - before
                if (n !in 0 until month.length) Text("", Modifier.weight(1f))
                else Day(month.first.plusDays(n.toLong()), n + 1, from, to, today, nepali, Modifier.weight(1f), onPick)
            }
        }
    }
}

@Composable
private fun Day(date: LocalDate, number: Int, from: LocalDate?, to: LocalDate?, today: LocalDate, nepali: Boolean, modifier: Modifier, onPick: (LocalDate) -> Unit) {
    val end = date == from || date == to
    val inside = from != null && to != null && date in from..to
    val said = date.format(spoken) + if (nepali) ", ${date.short(true)}" else ""
    val color = if (end) MaterialTheme.colorScheme.onPrimary else if (date == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier.height(48.dp).clip(MaterialTheme.shapes.small)
            .background(if (end) MaterialTheme.colorScheme.primary else if (inside) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
            .selectable(end || inside) { onPick(date) }
            .clearAndSetSemantics { contentDescription = said; selected = end || inside; onClick { onPick(date); true } },
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Text("$number", style = MaterialTheme.typography.bodyLarge, color = color)
        if (nepali) Text("${date.dayOfMonth}", style = MaterialTheme.typography.labelSmall, color = if (end) color else quietText)
    }
}
