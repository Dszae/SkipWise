package app.skipwise

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDateTime

/** Stands in for the phone's gallery. */
class FakeGallery : ContentProvider() {
    private val db = SQLiteDatabase.create(null)
    private fun file(uri: Uri) = File(context!!.cacheDir, "photo${ContentUris.parseId(uri)}")
    override fun onCreate(): Boolean {
        db.execSQL("CREATE TABLE images (_id INTEGER PRIMARY KEY, _display_name, mime_type, relative_path, date_added DEFAULT 0)")
        return true
    }
    override fun insert(uri: Uri, values: ContentValues?) = ContentUris.withAppendedId(uri, db.insertOrThrow("images", null, values))
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = db.query("images", p, s, a, null, null, o)
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = db.update("images", v, "_id=${ContentUris.parseId(uri)}", null)
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = db.delete("images", "_id=${ContentUris.parseId(uri)}", null)
    override fun getType(uri: Uri) = "image/jpeg"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class BoardsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test fun savesMovesAndDropsCancelledPhotos() {
        Robolectric.setupContentProvider(FakeGallery::class.java, "media")
        val boards = Boards(ui.activity)
        val now = LocalDateTime.of(2026, 12, 28, 11, 45)

        val cancelled = boards.create("Microprocessors", now)!!
        assertFalse(boards.keepIfTaken(cancelled))
        assertEquals(emptyList<BoardPhoto>(), boards.all())

        for (course in listOf("Theory of Computation", "Microprocessors")) {
            val uri = boards.create(course, now)!!
            ui.activity.contentResolver.openOutputStream(uri)!!.use { out ->
                Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF2E5E4E.toInt()) }
                    .compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            assertTrue(boards.keepIfTaken(uri))
        }

        val photos = mutableStateOf(boards.all())
        val opened = mutableListOf<BoardPhoto>()
        ui.setContent {
            SkipWiseTheme {
                Surface {
                    PhotosScreen(photos.value, emptyMap(), listOf("Microprocessors", "Theory of Computation"), { opened += it },
                        { boards.delete(it); photos.value = boards.all() }) { photo, to ->
                        boards.move(photo, to)
                        photos.value = boards.all()
                    }
                }
            }
        }
        val name = "Theory of Computation 2026-12-28 11.45.00.jpg"
        ui.onNodeWithContentDescription(name).performClick()
        assertEquals(name, opened.single().name)
        System.getenv("SHOTS")?.let { folder ->
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "7-photos.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        ui.onNodeWithContentDescription(name).performTouchInput { longClick() }
        ui.onNodeWithText("Move to Microprocessors").performClick()
        ui.onNodeWithText("2").assertExists()
        ui.onNodeWithText("Theory of Computation").assertDoesNotExist()

        ui.onNodeWithContentDescription(name).performTouchInput { longClick() }
        ui.onNodeWithText("Delete photo").performClick()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(2, boards.all().size)
        ui.onNodeWithContentDescription(name).performTouchInput { longClick() }
        ui.onNodeWithText("Delete photo").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.onNodeWithContentDescription(name).assertDoesNotExist()
        assertEquals(listOf("Microprocessors 2026-12-28 11.45.00.jpg"), boards.all().map { it.name })
    }
}
