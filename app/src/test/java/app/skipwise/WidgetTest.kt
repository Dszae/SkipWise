package app.skipwise

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi", application = OfflineApp::class)
class WidgetTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val monday = LocalDate.of(2026, 12, 28)
    private val slots = Ics.parse(javaClass.getResource("/routine.ics")!!.readText())
    private fun at(hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 12, 28, hour, minute)
    private fun Slot.cancelledOn(date: LocalDate) = Mark(course, date.toEpochDay(), start, Status.CANCELLED)

    @Test fun findsTheNextClass() {
        val routine = Routine(slots)
        val classes = slots.filter { it.isOn(monday) }.sortedBy { it.start }
        assertEquals(monday to classes[0], routine.nextClass(at(6)))
        // The class that's on stays until the minute it ends
        assertEquals(classes[1], routine.nextClass(at(12, 59))!!.second)
        assertEquals(classes[2], routine.nextClass(at(13))!!.second)
        assertEquals(classes[1], routine.copy(marks = listOf(classes[0].cancelledOn(monday))).nextClass(at(6))!!.second)
        assertEquals(monday.plusDays(1), routine.nextClass(at(20))!!.first)
        val holiday = routine.copy(marks = routine.classesBetween(monday, monday.plusDays(20)))
        assertEquals(monday.plusDays(21), holiday.nextClass(at(6))!!.first)
        assertNull(Routine().nextClass(at(6)))
        assertNull(Routine(listOf(slots[0].copy(firstDay = 0, weeks = 1))).nextClass(at(6))) // the semester is over
    }

    @Test fun showsTheClassAndFollowsAttendance() {
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val dao = RoutineDb.get(context).dao()
        val id = manager.createWidget(NextClassWidget::class.java, R.layout.widget_next_class)
        fun text(view: Int) = manager.getViewFor(id).findViewById<TextView>(view).let { if (it.visibility == View.VISIBLE) "${it.text}" else "" }
        fun refresh(now: LocalDateTime) = runBlocking { NextClassWidget.refresh(context, now) }
        fun shot(name: String, width: Int, height: Int) = System.getenv("SHOTS")?.let { folder ->
            val view = manager.getViewFor(id)
            fun px(dp: Int) = View.MeasureSpec.makeMeasureSpec(dp * 2, View.MeasureSpec.EXACTLY)
            view.measure(px(width), px(height))
            view.layout(0, 0, width * 2, height * 2)
            val bitmap = Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        // Adding the widget updates it in the background. That has to end first, as it goes by the real clock
        waitUntil { text(R.id.widget_course) == "Add your routine" }
        refresh(at(6))
        assertEquals("Add your routine", text(R.id.widget_course))
        assertEquals("", text(R.id.widget_figure))

        runBlocking {
            dao.replaceSlots(slots)
            dao.setBaseline(Baseline("Theory of Computation", 28, 32))
        }
        refresh(at(11, 45))
        assertEquals("Theory of Computation", text(R.id.widget_course))
        assertEquals("11:30 am, Mon 28 Dec, Lecture Room [E-305]", text(R.id.widget_time))
        assertEquals("5", text(R.id.widget_figure))
        assertEquals("skips left", text(R.id.widget_unit))
        shot("15-widget", 320, 110)
        shot("16-widget-small", 250, 110)

        // Below the limit, then with nothing recorded
        runBlocking { dao.setBaseline(Baseline("Theory of Computation", 10, 20)) }
        refresh(at(11, 45))
        assertEquals("Go", text(R.id.widget_figure))
        assertEquals("", text(R.id.widget_unit))
        assertEquals("You need the next 20 classes to get back to 75%", text(R.id.widget_reason))
        shot("17-widget-go", 320, 110)
        runBlocking { dao.clearBaselines() }
        refresh(at(11, 45))
        assertEquals("No attendance recorded yet", text(R.id.widget_reason))

        // Marking from a notification reaches the widget without the app being open
        manager.getViewFor(id).findViewById<TextView>(R.id.widget_course).text = "stale"
        context.sendBroadcast(Intent(context, ReminderReceiver::class.java).setAction(Reminders.MARK)
            .putExtra("course", slots[0].course).putExtra("date", monday.toEpochDay()).putExtra("start", slots[0].start)
            .putExtra("status", "WENT").putExtra("id", 1))
        waitUntil { text(R.id.widget_course) != "stale" }
    }

    private fun waitUntil(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done()) {
            assertTrue("Timed out", System.currentTimeMillis() < end)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }
}
