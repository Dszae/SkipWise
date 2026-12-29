package app.skipwise

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

/** Everything SkipWise stores except board photos, which are in the phone's gallery, and files attached to classes. */
data class Backup(
    val saved: LocalDate,
    val slots: List<Slot>,
    val marks: List<Mark>,
    val baselines: List<Baseline>,
    val minPercent: Int,
    val travel: Int,
    val name: String,
    val friends: List<String>, // their QR codes
    val deadlines: List<Deadline> = emptyList(),
    val lessons: List<Lesson> = emptyList(),
    val sessions: List<Session> = emptyList(),
) {
    fun write(): String = JSONObject()
        .put("skipwiseBackup", VERSION)
        .put("saved", saved.toEpochDay())
        .put("minPercent", minPercent).put("travel", travel).put("name", name)
        .put("friends", JSONArray(friends))
        .put("slots", JSONArray(slots.map {
            JSONObject().put("subject", it.subject).put("practical", it.practical).put("teacher", it.teacher).put("room", it.room)
                .put("day", it.day).put("start", it.start).put("end", it.end).put("firstDay", it.firstDay).put("weeks", it.weeks)
        }))
        .put("marks", JSONArray(marks.map {
            JSONObject().put("course", it.course).put("date", it.date).put("start", it.start).put("status", it.status.name)
        }))
        .put("baselines", JSONArray(baselines.map {
            JSONObject().put("course", it.course).put("attended", it.attended).put("held", it.held)
        }))
        .put("deadlines", JSONArray(deadlines.map {
            JSONObject().put("title", it.title).put("subject", it.subject).put("date", it.date).put("exam", it.exam).put("done", it.done)
        }))
        .put("lessons", JSONArray(lessons.map {
            JSONObject().put("course", it.course).put("date", it.date).put("start", it.start).put("notes", it.notes).put("done", it.done)
        }))
        .put("sessions", JSONArray(sessions.map {
            JSONObject().put("date", it.date).put("kind", it.kind.name).put("subject", it.subject).put("minutes", it.minutes)
        }))
        .toString()

    companion object {
        private const val VERSION = 1
        private const val MAX_BYTES = 20_000_000

        /** Null unless the whole file is sound, so a damaged one never replaces good attendance. */
        fun read(text: String): Backup? = runCatching {
            val json = JSONObject(text)
            require(json.getInt("skipwiseBackup") == VERSION)
            fun <T> list(key: String, item: (JSONObject) -> T) =
                json.getJSONArray(key).let { rows -> List(rows.length()) { item(rows.getJSONObject(it)) } }
            val days = -1_000_000L..1_000_000L // what LocalDate can hold, with room to add weeks
            val slots = list("slots") {
                Slot(subject = it.getString("subject"), practical = it.getBoolean("practical"), teacher = it.getString("teacher"),
                    room = it.getString("room"), day = it.getInt("day"), start = it.getInt("start"), end = it.getInt("end"),
                    firstDay = it.getLong("firstDay"), weeks = it.getInt("weeks"))
            }
            require(slots.isNotEmpty() && slots.all {
                it.day in 1..7 && it.start in 0 until it.end && it.end <= 1440 && it.firstDay in days && it.weeks >= 0
            })
            val marks = list("marks") {
                Mark(it.getString("course"), it.getLong("date"), it.getInt("start"), Status.valueOf(it.getString("status")))
            }
            require(marks.all { it.date in days && it.start in 0 until 1440 })
            val baselines = list("baselines") { Baseline(it.getString("course"), it.getInt("attended"), it.getInt("held")) }
            require(baselines.all { it.held <= 1000 && it.attended in 0..it.held })
            val saved = json.getLong("saved").also { require(it in days) }
            val friends = json.getJSONArray("friends").let { codes -> List(codes.length(), codes::getString) }
            // Backups made before 1.12 have none
            val deadlines = if (!json.has("deadlines")) emptyList() else list("deadlines") {
                Deadline(title = it.getString("title"), subject = it.getString("subject"), date = it.getLong("date"), exam = it.getBoolean("exam"),
                    done = it.optLong("done"))
            }
            require(deadlines.all { it.date in days && it.done in days })
            // Backups made before notes and study time have neither
            val lessons = if (!json.has("lessons")) emptyList() else list("lessons") {
                Lesson(it.getString("course"), it.getLong("date"), it.getInt("start"), it.getString("notes"), it.getBoolean("done"))
            }
            require(lessons.all { it.date in days && it.start in 0 until 1440 })
            val sessions = if (!json.has("sessions")) emptyList() else list("sessions") {
                Session(date = it.getLong("date"), kind = Activity.valueOf(it.getString("kind")), subject = it.getString("subject"), minutes = it.getInt("minutes"))
            }
            require(sessions.all { it.date in days && it.minutes in 1..1440 })
            Backup(LocalDate.ofEpochDay(saved), slots, marks, baselines, json.getInt("minPercent").coerceIn(50, 95),
                json.getInt("travel").coerceIn(0, 120), json.getString("name").take(30), friends, deadlines, lessons, sessions)
        }.getOrNull()

        /** Null when the file isn't a backup. Any file can be picked, so a huge one isn't read whole. */
        fun load(context: Context, uri: Uri): Backup? {
            val bytes = ByteArray(MAX_BYTES + 1)
            val size = (context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open")).use { it.readFully(bytes) }
            return if (size > MAX_BYTES) null else read(bytes.decodeToString(0, size))
        }
    }

    fun save(context: Context, uri: Uri) =
        // "wt" also shortens the file when an older, longer backup is overwritten
        (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Can't open")).use { it.write(write().toByteArray()) }
}
