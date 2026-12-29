package app.skipwise

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

private val monday = LocalDate.of(2026, 12, 28)
private fun slot(subject: String, day: Int, start: Int, room: String = "", weeks: Int = 0, firstDay: Long = 0) =
    Slot(subject = subject, day = day, start = start, end = start + 60, room = room, weeks = weeks, firstDay = firstDay)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OfflineApp::class)
class StudyLogicTest {
    @Test fun outlookMatchesCountingItOut() {
        for (min in listOf(50, 75, 80, 95)) for (held in 0..12) for (attended in 0..held) for (left in 0..12) {
            val now = Tally(attended, held)
            fun passes(missed: Int) = (attended + left - missed) * 100 >= min * (held + left)
            val most = (0..left).lastOrNull(::passes)
            val canMiss = Outlook(now, left, min).canMiss
            if (most == null) assertTrue(canMiss < 0) else assertEquals("$now $left $min", most, minOf(canMiss, left))
            assertEquals(Tally(attended + left, held + left), now.after(List(left) { true }).last())
        }
        assertEquals(listOf(50, 66, 50), Tally(1, 2).after(listOf(true, false)).map { it.percent })
    }

    @Test fun classesLeftEndWithTheSemesterAndSkipMarkedOnes() {
        val first = monday.minusWeeks(1).toEpochDay()
        val routine = Routine(listOf(slot("Maths", 1, 600, weeks = 4, firstDay = first), slot("Maths", 3, 600, weeks = 4, firstDay = first), slot("Physics", 1, 700)),
            listOf(Mark("Maths", monday.toEpochDay(), 600, Status.WENT), Mark("Maths", monday.toEpochDay() + 2, 600, Status.CANCELLED)))
        val end = routine.lastDay("Maths")!!
        assertEquals(monday.plusWeeks(3).minusDays(1), end)
        assertEquals(listOf(7L, 9L, 14L, 16L), routine.classesLeft("Maths", monday, end).map { it.date - monday.toEpochDay() })
        assertNull(routine.lastDay("Physics"))
        assertEquals(emptyList<Mark>(), routine.classesLeft("Maths", end.plusDays(1), end))
    }

    @Test fun comparesRoutines() {
        val saved = listOf(slot("Maths", 1, 600, "201", 16, 20000).copy(id = 1, teacher = "T"), slot("Maths", 3, 600, "201").copy(id = 2), slot("Physics", 2, 600).copy(id = 3))
        // A photo: other capitals, no rooms or dates
        assertTrue(compareRoutines(saved, saved.map { it.copy(id = 0, subject = it.subject.uppercase(), room = "", teacher = "", weeks = 0, firstDay = 0) }).all { it.same })

        val changes = compareRoutines(saved, listOf(slot("Maths", 1, 600, "305", 16, 20000), slot("Maths", 4, 660, "201"), slot("Chemistry", 1, 630)))
        assertEquals(listOf("Room: 201 → 305"), changes[0].details(false))
        assertEquals(listOf("Wednesday 10:00 am – 11:00 am → Thursday 11:00 am – 12:00 pm"), changes[1].details(false))
        assertNull(changes[2].before)
        assertEquals(Change(saved[2], null), changes[3])
        assertEquals(saved.toSet(), applyChanges(changes, emptySet()).toSet())
        assertEquals(setOf("Maths 305", "Maths 201", "Chemistry "), applyChanges(changes, setOf(0, 1, 2, 3)).map { "${it.subject} ${it.room}" }.toSet())
        assertEquals(listOf("Maths" to "Chemistry"), clashes(applyChanges(changes, setOf(0, 1, 2, 3))).map { it.first.subject to it.second.subject })
        // One ends as the other begins, or they run in different semesters
        assertEquals(0, clashes(listOf(slot("A", 1, 600), slot("B", 1, 660))).size)
        assertEquals(0, clashes(listOf(slot("A", 1, 600, weeks = 2, firstDay = 20000), slot("B", 1, 600, firstDay = 20014))).size)
    }

    @Test fun findsFormulasAndDefinitions() {
        assertEquals(listOf(
            Card("F = ?", "F = ma", true),
            Card("Inertia", "resistance to a change in motion", false),
            Card("A compiler", "a program that translates code", false),
            Card("Osmosis", "movement of water through a membrane", false),
        ), findCards("Chapter 3\nF = ma\nInertia: resistance to a\nchange in motion\n\nint x = 5;\nif a == b\nhttps://example.com/long\nA compiler is a program that translates code\nOsmosis is defined as movement of water through a membrane"))
    }

    @Test fun lessonCodesAreCheckedAndMerged() {
        val shared = SharedLesson(Lesson("Maths (Practical)", monday.toEpochDay(), 600, "Limits\n\tand \"गणित\""), listOf(Deadline(title = "Sheet 4", subject = "Maths", date = 21000, exam = false)))
        val code = ShareCode.writeLesson(shared)
        assertEquals(shared, ShareCode.readLesson(code))
        assertNull(ShareCode.read(code))
        assertNull(ShareCode.readLesson(code.dropLast(9)))
        assertNull(ShareCode.readLesson(ShareCode.writeLesson(SharedLesson(shared.lesson.copy(start = 9999), emptyList()))))
        assertNull(ShareCode.readLesson("SKIPLESSON1:"))

        // The user's own group meets later that day, and has notes
        val mine = Lesson("Maths (Practical)", monday.toEpochDay(), 780, "Mine", true)
        val routine = Routine(listOf(slot("Maths", 1, 780).copy(practical = true)), lessons = listOf(mine))
        val merged = routine.merge(shared.lesson)
        assertEquals(mine.copy(notes = "Mine\n\n${shared.lesson.notes}"), merged)
        assertEquals("a second scan adds nothing", merged, routine.copy(lessons = listOf(merged)).merge(shared.lesson))
    }

    @Test fun activityKeepsClassesAndStudyApart() {
        val d = monday.toEpochDay()
        fun mark(ago: Long, status: Status, start: Int = 600) = Mark("Maths", d - ago, start, status)
        val routine = Routine(listOf(slot("Maths", 1, 600)),
            listOf(mark(0, Status.WENT), mark(1, Status.WENT), mark(4, Status.CANCELLED), mark(5, Status.WENT), mark(6, Status.WENT), mark(6, Status.SKIPPED, 700)),
            deadlines = listOf(Deadline(1, "Essay", "Maths", d + 3, false, done = d)),
            sessions = listOf(Session(1, d - 1, Activity.STUDY, "Maths", 40), Session(2, d - 2, Activity.REVISION, "", 90)))
        val all = routine.activity(Activity.entries.toSet())
        assertEquals(Done(1, 1, emptyMap(), 1), all[d])
        assertEquals(1, all[d - 6]!!.classLevel)
        assertFalse(d - 4 in all)
        assertEquals("the day off and the cancelled one don't break it", Streak(3, 3), classStreak(all))
        assertEquals("nothing yet today doesn't break it", Streak(2, 2), studyStreak(all, monday))
        assertEquals(Streak(0, 2), studyStreak(all, monday.plusDays(1)))
        assertEquals(setOf(d - 1), routine.activity(timed.toSet(), "Maths").keys)
        assertEquals(Streak(0, 0), studyStreak(emptyMap(), monday))
        assertEquals(listOf(d - 6), routine.toCatchUp(monday).map { it.date })
        assertEquals(emptyList<Lesson>(), routine.copy(lessons = listOf(Lesson("Maths", d - 6, 700, done = true))).toCatchUp(monday))
        assertEquals(emptyList<Deadline>(), routine.upcoming(monday))
        assertEquals("no reminder once it's done", 0, routine.deadlines[0].alerts.size)
    }

    @Test fun attachesOnlySoundFiles() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val materials = Materials(context)
        val lesson = Lesson("Maths / II", 20000, 600)
        fun file(name: String, size: Int) = Uri.fromFile(File(context.cacheDir, name).apply { writeBytes(ByteArray(size)) })
        fun refused(name: String, size: Int) = runCatching { materials.add(lesson, file(name, size)) }.exceptionOrNull() is BadFile
        materials.add(lesson, file("Unit 1.PDF", 10))
        materials.add(lesson, file("Unit 1.PDF", 20))
        assertTrue(refused("game.apk", 10))
        assertTrue(refused("huge.pdf", 25_000_001))
        val saved = materials.all().getValue(Materials.folderName(lesson))
        assertEquals(listOf("Unit 1 (2).pdf" to 20L, "Unit 1.pdf" to 10L), saved.map { it.name to it.length() })
    }
}

/** Goes through the new screens in the real app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1500dp-xhdpi", application = OfflineApp::class)
class StudyAppTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) = System.getenv("SHOTS")?.let { folder ->
        ui.waitForIdle()
        val view = ui.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun waitFor(text: String) = ui.waitUntil(20_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()

    @Test fun missedClassToFlashcardsAndANewRoutine() {
        waitFor("Import .ics file")
        val vm = ViewModelProvider(ui.activity)[RoutineViewModel::class.java]
        val dao = RoutineDb.get(ui.activity).dao()
        val today = LocalDate.now()
        val slots = (1..7).flatMap { listOf(slot("Physics", it, 600, "201"), slot("Maths", it, 700)) }
        runBlocking {
            dao.replaceSlots(slots)
            dao.mark((1L..60L).flatMap { ago ->
                listOf("Physics" to 600, "Maths" to 700).map { (course, start) ->
                    Mark(course, today.toEpochDay() - ago, start, if (ago == 1L && course == "Physics" || ago % 7 == 0L && course == "Maths") Status.SKIPPED else Status.WENT)
                }
            })
            dao.setSessions((1L..60L).filter { it % 3 != 0L }.map { Session(date = today.toEpochDay() - it, kind = timed[(it % 3).toInt()], subject = "Physics", minutes = (it * 17 % 150 + 10).toInt()) })
        }
        waitFor("Catch up on 3 missed classes")
        shot("20-today")
        tap("Catch up on 3 missed classes")
        waitFor("To catch up")
        shot("21-notes")
        tap("To catch up")
        ui.onAllNodesWithText("Physics")[0].performClick()
        ui.onNodeWithContentDescription("Notes").performTextInput("Inertia: resistance to a change in motion\nF = ma")
        ui.waitUntil(10_000) { runBlocking { dao.lessonsNow() }.singleOrNull()?.notes?.endsWith("F = ma") == true }
        val pdf = File(ui.activity.cacheDir, "Unit 1.pdf").apply { writeText("x") }
        val lesson = runBlocking { dao.lessonsNow() }.single()
        ui.runOnUiThread { vm.attach(lesson, listOf(Uri.fromFile(pdf))) }
        waitFor("Unit 1.pdf")
        ui.onNodeWithText("I've caught up on this").performScrollTo().performClick()
        ui.waitUntil(10_000) { runBlocking { dao.lessonsNow() }.single().run { done && notes.endsWith("F = ma") } }
        shot("22-lesson")

        // Homework comes back to the same class
        ui.onNodeWithText("Add an assignment").performScrollTo().performClick()
        ui.onNodeWithText("Name, like Lab report 2").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Unit 1.pdf").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()

        tap("Revise")
        ui.onAllNodesWithText("Physics").let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        waitFor("Start flashcards")
        shot("23-revision")
        tap("Start flashcards")
        repeat(2) { tap("Show the answer"); tap("Knew it") }
        waitFor("Start flashcards")
        ui.waitUntil(10_000) { runBlocking { dao.sessionsNow() }.any { it.date == today.toEpochDay() && it.kind == Activity.REVISION && it.subject == "Physics" } }
        ui.onNodeWithContentDescription("Back").performClick()

        // A classmate's notes for a class that has none
        ui.runOnUiThread { vm.useCode(ShareCode.writeLesson(SharedLesson(Lesson("Maths", today.toEpochDay() - 1, 700, "Limits"), emptyList()))) }
        waitFor("Add these notes?")
        tap("Add")
        waitFor("The notes are added. Find them in Notes, under Maths.")
        tap("OK")
        assertEquals("Limits", runBlocking { dao.lessonsNow() }.single { it.course == "Maths" }.notes)

        tap("Attendance")
        waitFor("College minimum")
        ui.onAllNodesWithText("Physics")[0].performClick()
        waitFor("What if")
        ui.onNodeWithText("Miss all").performScrollTo().performClick()
        ui.onNodeWithText("Choose classes").performClick()
        shot("24-simulator")
        ui.onNodeWithContentDescription("Back").performClick()

        tap("Today")
        ui.onNodeWithText("Semester activity").performScrollTo().performClick()
        waitFor("Summary")
        ui.onNodeWithText("Semester").performScrollTo().performClick()
        shot("25-activity")
        ui.onNodeWithText("Add study time").performScrollTo().performClick()
        tap("Add 30 min")
        waitFor("Study, 30 min")
        ui.onNodeWithContentDescription("Back").performClick()

        // Importing never replaces the routine by itself
        val changed = slots.filterNot { it.subject == "Maths" && it.day == 7 }.map { if (it.subject == "Physics" && it.day == 1) it.copy(room = "305") else it } + slot("Chemistry", 2, 630)
        ui.runOnUiThread { vm.useCode(ShareCode.write(Student("", changed, emptyMap(), 75, today), withAttendance = false)) }
        waitFor("See what changes")
        tap("See what changes")
        waitFor("Make 3 changes")
        ui.onNodeWithText("Room: 201 → 305").assertExists()
        shot("26-changes")
        ui.onNodeWithText("Chemistry").performClick()
        assertEquals(14, runBlocking { dao.slotsNow() }.size)
        tap("Make 2 changes")
        waitFor("Attendance")
        ui.waitUntil(10_000) { runBlocking { dao.slotsNow() }.size == 13 }
        assertEquals("305", runBlocking { dao.slotsNow() }.single { it.subject == "Physics" && it.day == 1 }.room)
        assertEquals(120, runBlocking { dao.marksNow() }.size)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1100dp-night-xhdpi", application = OfflineApp::class)
class BoardScreenTest {
    @get:Rule val ui = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun correctsTextAndTags() {
        val photo = BoardPhoto(Uri.parse("content://media/1"), "Physics", "Physics 2026-12-28 11.45.00.jpg", setOf("unit 1"))
        var text = ""
        var tags = emptySet<String>()
        ui.setContent { SkipWiseTheme { androidx.compose.material3.Surface { BoardScreen(photo, "F = m", listOf("unit 1"), { text = it }, { tags = it }, {}) {} } } }
        ui.onNodeWithText("28 December, 11:45 am").assertExists()
        ui.onNodeWithText("Bookmarked").performClick()
        assertEquals(setOf("unit 1", BOOKMARK), tags)
        ui.onNodeWithText("Save the text").assertDoesNotExist()
        ui.onAllNodesWithText("F = m")[0].performTextInput("a")
        ui.onNodeWithText("Save the text").performScrollTo().performClick()
        assertTrue(text, text.length == 6)
        assertEquals(listOf(photo), listOf(photo).search("UNIT physics", emptyMap()))
        assertEquals(listOf(photo), listOf(photo).of(Lesson("Physics", monday.toEpochDay(), 700)))
        System.getenv("SHOTS")?.let { folder ->
            val view = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            ui.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "27-board-dark.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
