package app.skipwise

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.content.contentValuesOf
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class BoardPhoto(val uri: Uri, val album: String, val name: String, val tags: Set<String> = emptySet()) {
    /** From the name the app gave it. Null if it was renamed in the gallery. */
    val taken: LocalDateTime? get() = Regex("""\d{4}-\d{2}-\d{2} \d{2}\.\d{2}\.\d{2}""").find(name)
        ?.let { runCatching { LocalDateTime.parse(it.value, stamp) }.getOrNull() }
}

/** A tag every photo can have, for the ones to find again fast. */
const val BOOKMARK = "Bookmarked"

private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ENGLISH)

/** Photos whose subject, tags or board text have every word of [query]. [texts] is keyed by photo name. */
fun List<BoardPhoto>.search(query: String, texts: Map<String, String>): List<BoardPhoto> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return filter { photo -> "${photo.album} ${photo.tags.joinToString(" ")} ${texts[photo.name].orEmpty()}".let { text -> words.all { text.contains(it, ignoreCase = true) } } }
}

private const val ROOT = "Pictures/SkipWise/"

@get:ChecksSdkIntAtLeast(api = 29)
val boardsSupported get() = Build.VERSION.SDK_INT >= 29

/** Subject as a folder name: the gallery rejects some characters and long names. */
fun albumName(course: String) =
    course.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim(' ', '.').take(80).ifEmpty { "Class" }

/**
 * Board photos live in the phone's own gallery, one album per subject, so they outlast the app
 * and need no permission. Android only allows that from version 10.
 */
@SuppressLint("InlinedApi") // only made when boardsSupported
class Boards(context: Context) {
    private val resolver = context.contentResolver
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Makes an empty photo for the camera to fill. */
    fun create(course: String, now: LocalDateTime): Uri? = resolver.insert(images, contentValuesOf(
        MediaStore.Images.Media.DISPLAY_NAME to "${albumName(course)} ${now.format(stamp)}.jpg",
        MediaStore.Images.Media.MIME_TYPE to "image/jpeg",
        MediaStore.Images.Media.RELATIVE_PATH to ROOT + albumName(course),
    ))

    /** Drops the photo if the camera was cancelled. Goes by content, as some cameras misreport success. */
    fun keepIfTaken(uri: Uri): Boolean {
        val size = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: 0
        if (size == 0L) resolver.delete(uri, null, null)
        return size != 0L
    }

    fun move(photo: BoardPhoto, course: String) {
        resolver.update(photo.uri, contentValuesOf(
            MediaStore.Images.Media.RELATIVE_PATH to ROOT + albumName(course)), null, null)
    }

    fun delete(photo: BoardPhoto) = resolver.delete(photo.uri, null, null)

    /** Newest first. */
    fun all(): List<BoardPhoto> {
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DISPLAY_NAME)
        return resolver.query(images, columns, "${columns[1]} LIKE ?", arrayOf("$ROOT%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC, ${columns[0]} DESC")?.use { rows ->
            buildList {
                while (rows.moveToNext()) add(BoardPhoto(
                    ContentUris.withAppendedId(images, rows.getLong(0)),
                    rows.getString(1).removePrefix(ROOT).trim('/'), rows.getString(2)))
            }
        }.orEmpty()
    }
}
