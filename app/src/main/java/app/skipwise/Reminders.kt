package app.skipwise

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

const val MINUTES_BEFORE = 15L

/** A notification due at [at]: before a class with the verdict, or after it to ask about attendance. */
data class Nudge(val at: LocalDateTime, val slot: Slot, val date: LocalDate, val after: Boolean)

/** The earliest nudges later than [from]. Several when classes share a time. */
fun nextNudges(slots: List<Slot>, from: LocalDateTime): List<Nudge> {
    // Looks far enough ahead to cross a long holiday or reach a semester that hasn't started
    for (offset in 0L..180L) {
        val date = from.toLocalDate().plusDays(offset)
        val due = slots.filter { it.isOn(date) }.flatMap { s ->
            val midnight = date.atStartOfDay()
            listOf(
                Nudge(midnight.plusMinutes(s.start - MINUTES_BEFORE), s, date, false),
                Nudge(midnight.plusMinutes(s.end.toLong()), s, date, true),
            )
        }.filter { it.at > from }
        val first = due.minOfOrNull { it.at } ?: continue
        return due.filter { it.at == first }
    }
    return emptyList()
}

/** Why reminders may not arrive. */
enum class ReminderProblem(val text: String, val fix: String) {
    OFF("Notifications are off, so you won't get reminders before class", "Turn on"),
    STOPPED("Your phone held back a reminder. Let SkipWise run in the background, and turn on Autostart if your phone has it", "Fix"),
    BATTERY("Your phone may hold back reminders to save battery. Let SkipWise run in the background", "Allow"),
}

object Reminders {
    private const val DUE = "reminderDue"
    private const val MISSED = "reminderMissed"
    private const val BATTERY_ASKED = "batteryAsked"
    private const val CHANNEL = "classes"
    private const val DEADLINES = "deadlines"
    const val FIRE = "app.skipwise.FIRE"
    const val MARK = "app.skipwise.MARK"

    suspend fun schedule(context: Context, from: LocalDateTime = LocalDateTime.now()) {
        noticeMissed(context)
        PublicHolidays.cancelClasses(context, from.toLocalDate())
        NextClassWidget.refresh(context)
        val alarms = context.getSystemService(AlarmManager::class.java)
        val dao = RoutineDb.get(context).dao()
        val next = (nextNudges(dao.slotsNow(), from).map { it.at } + dao.deadlinesNow().flatMap { it.alerts }.filter { it > from }).minOrNull()
        val intent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, ReminderReceiver::class.java).setAction(FIRE).putExtra("at", next.toString()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val millis = next?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        context.prefs().edit { if (millis == null) remove(DUE) else putLong(DUE, millis) }
        if (millis == null) return alarms.cancel(intent)
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
    }

    /** A reminder that's still waiting well after its time was held back, unless the phone was off. */
    private fun noticeMissed(context: Context) {
        val due = context.prefs().getLong(DUE, Long.MAX_VALUE)
        val now = System.currentTimeMillis()
        if (due < now - 5 * 60_000 && due > now - SystemClock.elapsedRealtime()) context.prefs().edit { putBoolean(MISSED, true) }
    }

    fun problem(context: Context): ReminderProblem? {
        val manager = context.getSystemService(NotificationManager::class.java)
        return when {
            !manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE -> ReminderProblem.OFF
            context.prefs().getBoolean(MISSED, false) -> ReminderProblem.STOPPED
            !runsFreely(context) && !context.prefs().getBoolean(BATTERY_ASKED, false) -> ReminderProblem.BATTERY
            else -> null
        }
    }

    private fun runsFreely(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** The phone's own screen for solving it. */
    fun fix(context: Context, problem: ReminderProblem): Intent = when {
        problem == ReminderProblem.OFF -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        // Autostart has no common screen, but phones that have it link to it from here
        runsFreely(context) -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        else -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    }

    /** Quiet until the next reminder is held back. */
    fun dismissProblem(context: Context) = context.prefs().edit { remove(MISSED); putBoolean(BATTERY_ASKED, true) }

    suspend fun fire(context: Context, at: LocalDateTime) {
        val dao = RoutineDb.get(context).dao()
        val marks = dao.marksNow()
        val baselines = dao.baselinesNow()
        for (nudge in nextNudges(dao.slotsNow(), at.minusNanos(1))) {
            if (nudge.at != at) continue
            val slot = nudge.slot
            if (marks.any { it.course == slot.course && it.date == nudge.date.toEpochDay() && it.start == slot.start }) continue
            show(context, nudge, tally(slot.course, marks, baselines).verdict(context.minPercent()),
                cancelWarning(slot, marks, nudge.date))
        }
        dao.deadlinesNow().filter { at in it.alerts }.forEach { show(context, it, at.toLocalDate()) }
        schedule(context, at)
    }

    private fun show(context: Context, deadline: Deadline, today: LocalDate) {
        if (!allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(DEADLINES, "Exams and assignments", NotificationManager.IMPORTANCE_HIGH))
        val kind = if (deadline.exam) "Exam" else "Assignment due"
        manager.notify("deadline|${deadline.id}".hashCode(), NotificationCompat.Builder(context, DEADLINES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$kind ${countdown(deadline.day, today).lowercase()}")
            .setContentText(listOf(deadline.title, deadline.subject).filter { it.isNotBlank() }.joinToString(", "))
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build())
    }

    private fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun show(context: Context, nudge: Nudge, verdict: Verdict, warning: String?) {
        if (!allowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Classes", NotificationManager.IMPORTANCE_HIGH))
        val slot = nudge.slot
        // Same id before and after, so the attendance question replaces the reminder
        val id = "${slot.course}|${nudge.date}|${slot.start}".hashCode()
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (nudge.after) {
            builder.setContentTitle("Did you go to ${slot.course}?")
            for (status in Status.entries) builder.addAction(0, status.label, markIntent(context, nudge, status, id))
        } else {
            val text = listOfNotNull(verdict.text, warning, slot.room.ifBlank { null }).joinToString(" ")
            builder.setContentTitle("${slot.course} at ${slot.start.asTime()}")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        manager.notify(id, builder.build())
    }

    private fun markIntent(context: Context, nudge: Nudge, status: Status, id: Int): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(MARK)
            .setData(Uri.parse("skipwise:$id/$status")) // makes each button's intent distinct
            .putExtra("course", nudge.slot.course).putExtra("date", nudge.date.toEpochDay())
            .putExtra("start", nudge.slot.start).putExtra("status", status.name).putExtra("id", id)
        return PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    Reminders.FIRE -> Reminders.fire(context, LocalDateTime.parse(intent.getStringExtra("at")))
                    Reminders.MARK -> {
                        RoutineDb.get(context).dao().mark(listOf(Mark(
                            intent.getStringExtra("course")!!, intent.getLongExtra("date", 0),
                            intent.getIntExtra("start", 0), Status.valueOf(intent.getStringExtra("status")!!))))
                        NextClassWidget.refresh(context)
                        context.getSystemService(NotificationManager::class.java).cancel(intent.getIntExtra("id", 0))
                    }
                    else -> Reminders.schedule(context) // reboot, app update, clock or timezone change
                }
            } finally {
                pending.finish()
            }
        }
    }
}
