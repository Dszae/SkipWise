package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** Something to remember: a formula, or a term and its meaning. */
data class Card(val front: String, val back: String, val formula: Boolean)

private val formula = Regex("""([^=<>!:]{1,40})=([^=].*)""")
private val definition = Regex("""(\p{L}[^:=]{1,60}?)\s*(?::-|:(?!/)|\s[-–—]\s|\bis defined as\b|\brefers to\b|\bmeans\b|\bis(?=\s(?:an?|the)\s))\s*(.{8,})""", RegexOption.IGNORE_CASE)

/** Finds formulas and definitions by how they're written. It runs on the phone, and only as well as the text was read. */
fun findCards(text: String): List<Card> {
    // Boards wrap: a line starting in lower case carries on from the one above, unless either is a formula
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.fold(emptyList<String>()) { done, line ->
        if (done.isNotEmpty() && line.first().isLowerCase() && '=' !in line && '=' !in done.last()) done.dropLast(1) + "${done.last()} $line" else done + line
    }
    return lines.mapNotNull { line ->
        val equation = formula.matchEntire(line)
        if (equation != null) {
            if (line.endsWith(";") || equation.groupValues[1].isBlank()) null // code, or half a formula
            else Card("${equation.groupValues[1].trim()} = ?", line, true)
        } else definition.matchEntire(line)?.let { Card(it.groupValues[1].trim(), it.groupValues[2].trim(), false) }
    }.distinct()
}

/** Everything to revise for a course, from its class notes and board photos. */
fun cardsFor(course: String, lessons: List<Lesson>, photos: List<BoardPhoto>, texts: Map<String, String>): List<Card> =
    (lessons.filter { it.course == course }.sortedBy { it.date }.map { it.notes } +
        photos.filter { it.album == albumName(course) }.sortedBy { it.taken }.map { texts[it.name].orEmpty() }).flatMap(::findCards).distinct()

/** A revision sheet, and the same as flashcards. The time spent on the cards is counted as revision. */
@Composable
fun RevisionScreen(course: String, cards: List<Card>, onRevised: (Int) -> Unit, onBack: () -> Unit) {
    var queue by rememberSaveable { mutableStateOf<List<Int>?>(null) } // null shows the sheet
    var shown by rememberSaveable { mutableStateOf(false) }
    var began by rememberSaveable { mutableLongStateOf(0) }
    fun next(rest: List<Int>) {
        shown = false
        queue = rest.ifEmpty { onRevised(((System.currentTimeMillis() - began) / 60_000).toInt().coerceIn(1, 180)); null }
    }
    val left = queue?.filter { it in cards.indices }
    BackHandler { if (left != null) queue = null else onBack() }
    Page(course, when {
        left != null -> if (left.size == 1) "1 card left" else "${left.size} cards left"
        cards.isEmpty() -> null
        else -> "Formulas and definitions from your notes and board photos"
    }, { if (left != null) queue = null else onBack() }) {
        val card = left?.firstOrNull()?.let { cards[it] }
        if (card != null) {
            BoardPanel {
                Text(card.front, style = MaterialTheme.typography.headlineSmall)
                if (shown) Text(card.back, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge, color = Board.gold)
            }
            if (!shown) MainButton("Show the answer", Modifier.fillMaxWidth()) { shown = true }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SideButton("Again", Modifier.weight(1f)) { next(left.drop(1) + left.first()) }
                MainButton("Knew it", Modifier.weight(1f)) { next(left.drop(1)) }
            }
        } else if (cards.isEmpty()) {
            Text("Nothing to revise yet. SkipWise looks for lines like \"F = ma\" and \"Inertia: resistance to a change in motion\" in your class notes and board photos. " +
                "If a board was misread, open the photo and correct its text.", style = MaterialTheme.typography.bodyMedium, color = quietText)
        } else {
            MainButton("Start flashcards", Modifier.fillMaxWidth()) { began = System.currentTimeMillis(); shown = false; queue = cards.indices.shuffled() }
            CardList(cards)
        }
    }
}

@Composable
private fun CardList(cards: List<Card>) {
    for ((title, some) in listOf("Formulas" to cards.filter { it.formula }, "Definitions" to cards.filter { !it.formula })) {
        if (some.isEmpty()) continue
        SectionTitle(title)
        Panel {
            some.forEachIndexed { i, card ->
                if (i > 0) Hairline()
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    if (!card.formula) Text(card.front, style = MaterialTheme.typography.titleSmall)
                    Text(card.back, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** One board photo with the words read from it, which can be corrected. The photo itself is never changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoardScreen(photo: BoardPhoto, text: String?, tags: List<String>, onText: (String) -> Unit, onTags: (Set<String>) -> Unit, onGallery: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var typed by rememberSaveable(photo.name, text) { mutableStateOf(text.orEmpty()) }
    var tag by rememberSaveable { mutableStateOf("") }
    Page(photo.album, photo.taken?.let { "${it.toLocalDate().short(usesNepaliDates())}, ${(it.hour * 60 + it.minute).asTime()}" }, onBack) {
        val image = thumbnail(photo, 1200)
        if (image != null) Image(image, "Board photo", Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium), contentScale = ContentScale.FillWidth)
        SideButton("Open in gallery", Modifier.fillMaxWidth(), onGallery)

        SectionTitle("Tags")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (one in (listOf(BOOKMARK) + tags + photo.tags).distinct())
                FilterChip(one in photo.tags, { onTags(if (one in photo.tags) photo.tags - one else photo.tags + one) }, { Text(one) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(tag, { tag = it.take(30) }, Modifier.weight(1f), label = { Text("New tag") }, singleLine = true, shape = MaterialTheme.shapes.small)
            TextButton({ onTags(photo.tags + tag.trim()); tag = "" }, Modifier.padding(top = 8.dp), enabled = tag.isNotBlank()) { Text("Add") }
        }

        SectionTitle("Words on the board")
        if (text == null) Text("Still reading this photo", style = MaterialTheme.typography.bodyMedium, color = quietText)
        else {
            OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), minLines = 3, shape = MaterialTheme.shapes.small)
            Text("Fix anything that was misread. Search and flashcards use this text.", style = MaterialTheme.typography.bodySmall, color = quietText)
            if (typed != text) MainButton("Save the text", Modifier.fillMaxWidth()) { onText(typed) }
            CardList(findCards(text))
        }
    }
}
