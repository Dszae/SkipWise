# Product upgrade: what's done and what's left

Written on 29 December 2026. The upgrade has seven features. Everything that works without a server is built. What's left needs a server, accounts or an AI key.

## Done

| Feature | Where in the app | Code |
|---|---|---|
| What did I miss? | Notes, Classes | `Lessons.kt` |
| Board to revision | Notes, Board photos and Revise | `Revision.kt`, `Boards.kt` |
| Attendance recovery simulator | Attendance, tap a subject | `Recovery.kt` |
| Routine change detector | Shown when a routine is imported over another | `Changes.kt` |
| Semester heatmap | Today, Semester activity | `Activity.kt` |

How they connect:

- Marking a class as skipped puts it on the catch-up list. Today counts the last two weeks.
- Board photos show up on the page of the class they were taken in, going by subject and date.
- Class notes and board text both feed the flashcards. Finishing the cards adds revision time to the heatmap.
- An assignment marked as done counts on the heatmap and stops its reminders.
- The simulator uses recorded attendance and the classes left in the routine.

### Data

The database went from version 2 to 3. The change adds `lessons`, `sessions` and a `done` column on `deadlines`, and leaves existing rows alone. Backup files gained the same data, and older ones still open.

Attached files are in the app's own storage under `materials`, 25 MB each at most. They're left out of Android's cloud backup, which stops completely above 25 MB, and out of SkipWise's backup file.

## Left to do

**AI notes.** Formulas, definitions and flashcards come from simple text rules on the phone. Written summaries, better reading of handwriting and Nepali text need an AI service. Its key can't go inside the app, where anyone could take it out, so this needs a small server or a key each user types in.

**Campus Pulse.** Not started. It needs a shared database, some form of sign-in, rate limits and someone to moderate reports. A confirmed cancellation should then mark the class as cancelled through `RoutineViewModel.setMarks`.

**Routine marketplace.** Not started. It needs the same server. Imports should go through `RoutineViewModel.review(slots, imported = true)`, which already compares them with the saved routine and never overwrites it. Somebody also has to decide what makes a timetable "official".

**Sync between phones.** Not started, and it needs accounts. Until then, the backup file moves data to a new phone.

**Smaller gaps**

- Study time is typed in or comes from flashcards. There's no timer.
- A class's files travel through Android's share sheet, because a QR code only has room for text.
- Clashes are checked when a routine is imported, not when it's edited by hand.
- 1.14 has had one quick try on a real phone. The camera, opening and sending files, and scanning a class code haven't been checked there one by one.
