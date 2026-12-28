package app.skipwise

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The home screen widget: the class that's on or comes next, and how many more can be skipped. */
class NextClassWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch { try { refresh(context) } finally { pending.finish() } }
    }

    companion object {
        /** One at a time, so a refresh that read older attendance can't finish last. */
        private val turn = Mutex()

        /** Called when a class ends and when attendance changes, as the widget can't notice either itself. */
        suspend fun refresh(context: Context, now: LocalDateTime = LocalDateTime.now()) = turn.withLock {
            val manager = AppWidgetManager.getInstance(context) ?: return@withLock // some phones have no widgets
            val ids = manager.getAppWidgetIds(ComponentName(context, NextClassWidget::class.java))
            if (ids.isEmpty()) return@withLock
            val dao = RoutineDb.get(context).dao()
            manager.updateAppWidget(ids, draw(context,
                Routine(dao.slotsNow(), dao.marksNow(), dao.baselinesNow(), context.minPercent()), now))
        }

        private fun draw(context: Context, routine: Routine, now: LocalDateTime) =
            RemoteViews(context.packageName, R.layout.widget_next_class).apply {
                val next = routine.nextClass(now)
                fun show(id: Int, text: String) {
                    setTextViewText(id, text)
                    setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE)
                }
                if (next == null) {
                    show(R.id.widget_time, "SkipWise")
                    show(R.id.widget_course, if (routine.slots.isEmpty()) "Add your routine" else "No classes coming up")
                    for (id in listOf(R.id.widget_reason, R.id.widget_figure, R.id.widget_unit)) show(id, "")
                } else {
                    val (date, slot) = next
                    val tally = routine.tally(slot.course)
                    val figure = tally.skipFigure(routine.minPercent)
                    // A full date, because "Today" would be wrong after midnight
                    show(R.id.widget_time, listOf(slot.start.asTime(), date.format(day), slot.room).filter { it.isNotBlank() }.joinToString(", "))
                    show(R.id.widget_course, slot.course)
                    show(R.id.widget_reason, tally.reason(routine.minPercent))
                    show(R.id.widget_figure, figure)
                    show(R.id.widget_unit, when (figure) { "Go" -> ""; "1" -> "skip left"; else -> "skips left" })
                }
                setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            }

        private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    }
}

/** The class that's on, or else the next one that isn't cancelled. Looks as far ahead as reminders do. */
fun Routine.nextClass(now: LocalDateTime): Pair<LocalDate, Slot>? {
    val cancelled = marks.filter { it.status == Status.CANCELLED }.map { Triple(it.course, it.date, it.start) }.toSet()
    return (0L..180L).asSequence().map { now.toLocalDate().plusDays(it) }.flatMap { date ->
        slots.filter { it.isOn(date) && Triple(it.course, date.toEpochDay(), it.start) !in cancelled &&
            date.atStartOfDay().plusMinutes(it.end.toLong()) > now }.sortedBy { it.start }.map { date to it }
    }.firstOrNull()
}
