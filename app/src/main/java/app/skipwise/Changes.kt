package app.skipwise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** A class in the saved routine and what an imported one makes of it. Null before means it's new, null after that it's gone. */
data class Change(val before: Slot?, val after: Slot?) {
    val same get() = before == after

    /** What's different, one line each. */
    fun details(nepali: Boolean): List<String> {
        val old = before
        val new = after
        if (old == null || new == null) return listOf((new ?: old!!).run { listOf(time(), room).filter { it.isNotBlank() }.joinToString(", ") })
        fun String.orNone() = ifBlank { "none" }
        return buildList {
            if (old.time() != new.time()) add("${old.time()} → ${new.time()}")
            if (old.room != new.room) add("Room: ${old.room.orNone()} → ${new.room.orNone()}")
            if (old.teacher != new.teacher) add("Teacher: ${old.teacher.orNone()} → ${new.teacher.orNone()}")
            if (old.firstDay != new.firstDay || old.weeks != new.weeks) add("Semester: ${old.semester(nepali)} → ${new.semester(nepali)}")
        }
    }
}

private fun Slot.time() = "${dayName(day)} ${hours()}"
private fun Slot.semester(nepali: Boolean) =
    (if (firstDay == 0L) "any date" else "from ${LocalDate.ofEpochDay(firstDay).short(nepali)}") + if (weeks == 0) "" else ", $weeks weeks"

/** Pairs each imported class with the saved one it most likely replaces. */
fun compareRoutines(saved: List<Slot>, imported: List<Slot>): List<Change> {
    val left = saved.toMutableList()
    val pairs = arrayOfNulls<Slot>(imported.size)
    fun course(a: Slot, b: Slot) = a.course.equals(b.course, ignoreCase = true)
    fun time(a: Slot, b: Slot) = a.day == b.day && a.start == b.start && a.end == b.end
    // The closest matches are taken first, so a moved class doesn't claim the twin that stayed
    val rules = listOf<(Slot, Slot) -> Boolean>(
        { a, b -> course(a, b) && time(a, b) && a.room == b.room },
        { a, b -> course(a, b) && time(a, b) },
        { a, b -> course(a, b) && a.day == b.day },
        { a, b -> course(a, b) },
    )
    for (rule in rules) imported.forEachIndexed { i, slot ->
        if (pairs[i] == null) left.find { rule(it, slot) }?.let { pairs[i] = it; left.remove(it) }
    }
    val changes = imported.mapIndexed { i, slot ->
        val old = pairs[i] ?: return@mapIndexed Change(null, slot)
        // A photo has no rooms or dates, which doesn't mean they're gone. The old spelling keeps the attendance
        val dated = slot.firstDay != 0L || slot.weeks != 0
        Change(old, slot.copy(id = old.id, subject = old.subject, room = slot.room.ifBlank { old.room }, teacher = slot.teacher.ifBlank { old.teacher },
            firstDay = if (dated) slot.firstDay else old.firstDay, weeks = if (dated) slot.weeks else old.weeks))
    }
    return changes + left.map { Change(it, null) }
}

/** The routine with only the [accepted] changes made. */
fun applyChanges(changes: List<Change>, accepted: Set<Int>): List<Slot> =
    changes.mapIndexedNotNull { i, change -> if (i in accepted) change.after else change.before }.sortedWith(compareBy({ it.day }, { it.start }))

/** Classes held at the same time in the same weeks. */
fun clashes(slots: List<Slot>): List<Pair<Slot, Slot>> {
    fun Slot.over() = if (weeks == 0) Long.MAX_VALUE else firstDay + weeks * 7L
    return slots.flatMapIndexed { i, a -> slots.drop(i + 1).filter { b ->
        a.day == b.day && a.start < b.end && b.start < a.end && a.firstDay < b.over() && b.firstDay < a.over()
    }.map { a to it } }
}

/** Shows what an import would change. Nothing is saved until the user agrees, and each change can be left out. */
@Composable
fun ChangesScreen(saved: List<Slot>, imported: List<Slot>, nepali: Boolean, onBack: () -> Unit, onSave: (List<Slot>) -> Unit) {
    BackHandler(onBack = onBack)
    val changes = remember(saved, imported) { compareRoutines(saved, imported) }
    var accepted by rememberSaveable(changes.size) { mutableStateOf(changes.indices.filter { !changes[it].same }) }
    val result = applyChanges(changes, accepted.toSet())
    val known = remember(saved) { clashes(saved).toSet() }
    val clashing = clashes(result).filter { it !in known }
    val groups = changes.withIndex().filter { !it.value.same }.groupBy {
        when { it.value.before == null -> "New"; it.value.after == null -> "Removed"; else -> "Changed" }
    }
    val same = changes.count { it.same }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = screenPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                ScreenTitle("What changes", when {
                    groups.isEmpty() -> "Nothing. It's the same as the routine you have."
                    same == 0 -> "Untick anything you don't want. Your attendance is kept."
                    else -> "${if (same == 1) "1 class stays" else "$same classes stay"} the same. Untick anything you don't want. Your attendance is kept."
                })
            }
            if (clashing.isNotEmpty()) item {
                Panel {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                        Text("Classes at the same time", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        for ((a, b) in clashing) Text("${a.course} and ${b.course}, ${dayName(b.day)} ${maxOf(a.start, b.start).asTime()}",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            for (title in listOf("Changed", "New", "Removed")) {
                val rows = groups[title] ?: continue
                item { SectionTitle("$title (${rows.size})") }
                item {
                    Panel {
                        rows.forEachIndexed { n, (i, change) ->
                            if (n > 0) Hairline()
                            Row(Modifier.fillMaxWidth().toggleable(i in accepted, role = Role.Checkbox) { accepted = if (it) accepted + i else accepted - i }
                                .padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                                Checkbox(i in accepted, null)
                                Column(Modifier.weight(1f)) {
                                    Text((change.before ?: change.after!!).course, style = MaterialTheme.typography.titleMedium)
                                    for (line in change.details(nepali)) Text(line, style = MaterialTheme.typography.bodySmall, color = quietText)
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(20.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
            SideButton("Back", onClick = onBack)
            MainButton(when (accepted.size) { 0 -> "No changes chosen"; 1 -> "Make 1 change"; else -> "Make ${accepted.size} changes" },
                Modifier.weight(1f), accepted.isNotEmpty() && result.isNotEmpty()) { onSave(result) }
        }
    }
}
