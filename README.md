# SkipWise

**Can I skip this class?** SkipWise is a free Android app that answers that for every class on your college routine.

A calendar tells you when class is. SkipWise tells you "5 skips left" or "Go. Skip this and you're at 73%." When you do skip, it keeps a list of what you missed, with a place for the notes, files and board photos you need to catch up.

[**Download the APK**](https://github.com/Dszae/SkipWise/releases/latest) · Android 8 or newer · No ads, no account

<p>
  <img src="docs/today.png" width="24%" alt="Today's classes, each saying whether you can afford to skip it">
  <img src="docs/plan.png" width="24%" alt="Suggested days to skip, and days a group of friends can all skip">
  <img src="docs/attendance.png" width="24%" alt="Attendance percentage for each subject">
  <img src="docs/report.png" width="24%" alt="A weekly damage report showing 81% attendance and four skipped classes">
</p>
<p>
  <img src="docs/class.png" width="24%" alt="A missed class with its notes, an attached PDF, assignments and share buttons">
  <img src="docs/what-if.png" width="24%" alt="Trying out what happens to attendance if every class left is missed">
  <img src="docs/activity.png" width="24%" alt="A map of the semester showing classes attended and time studied each day">
  <img src="docs/changes.png" width="24%" alt="An imported routine compared with the saved one, with a tick box for each change">
</p>

## Features

**Plan your bunks**

- **Find me a holiday.** Finds the most days off in a row for the fewest missed classes, without dropping below your limit.
- **Gang bunk.** Scan your friends' QR codes, from their screen or a picture they send, and get a day you can all skip. It names whoever can't.
- **Is it worth going?** Warns you when a day has at least as much travel as class.
- **Damage report.** Turns your week into a picture for your story, with a rude comment.

**Stay above the limit**

- **An answer for every class**, based on your college's minimum attendance. Theory and practical are counted separately, and cancelled classes don't count.
- **Exams and assignments** with a countdown on Today and reminders the evening before and that morning. Exam days are never suggested for skipping.
- **What if?** Tap a subject in Attendance and try it out: go to everything, miss a number of classes, or pick them one by one. It shows where you'd finish, and says so if the limit is out of reach.
- **Home screen widget** with your next class and how many more you can skip.
- **Reminders** 15 minutes before class, with the answer. When class ends it asks if you went, and you can reply from the notification.
- **Unmarked classes.** Today tells you when a class from the last two weeks isn't marked and takes you to it.
- **Public holidays in Nepal** cancel classes by themselves, every year, on phones set to Nepal's time. Dashain, Tihar, Lhosar and the rest are worked out from the moon. If your college has class anyway, one tap puts it back.
- **Longer college holidays:** pick the first and last day, and every class between them is cancelled.
- **Cancellation warnings** for classes that often don't happen: "Cancelled 4 of the last 6 Fridays. Check before you leave home."

**Keep the notes**

- **Board photos** go into an album for the class you're in, or any subject you choose, in your phone's own gallery (Android 10 or newer).
- **Board search** finds a photo by the words written on it. You can correct what was misread, and add tags and bookmarks.
- **Catch up on what you missed.** Every class has a page for notes, files (PDF, pictures, Office documents), its board photos and assignments. Skipped classes wait in a list until you've caught up.
- **Share a class** as a QR code with your notes and assignments, or send the files too. Your attendance isn't in it.
- **Revision sheets and flashcards** from lines like "F = ma" and "Inertia: resistance to a change in motion" in your notes and board photos. This runs on the phone and goes by how a line is written, so it won't catch everything.
- **Semester activity:** a map of every day, with classes attended and time studied shown separately, plus streaks and totals by subject.

**Set up fast**

- Import your routine from an `.ics` file, a photo of the timetable, or a classmate's QR code.
- Importing again shows what changed, warns about classes at the same time, and lets you turn down any change.
- Save a backup file and restore it on a new phone, from the **i** on Today.
- Updates arrive inside the app: it tells you when a new version is ready, and you tap Update.

## Install

1. Open the [latest release](https://github.com/Dszae/SkipWise/releases/latest) on your phone and tap `SkipWise.apk`.
2. Open the file. Android will ask you to allow installs from your browser, because the app isn't on the Play Store.
3. Import your routine, set your college's minimum attendance, and add the attendance you already have.

SkipWise is new and has had little testing on real phones. If something breaks, use Report a problem in the app (behind the **i** on Today), or [open an issue](https://github.com/Dszae/SkipWise/issues). Your college's own attendance record is still the one that counts.

## Privacy

There's no account and no tracking. SkipWise goes online only to get updates from GitHub, and to send a problem report through the developer's website when you write one, and it's built so Google's photo reading library can't send usage statistics. Your attendance leaves the phone only if you show someone your Gang bunk code, share a report, send a class's notes or files, save a backup somewhere else, or have Android's backup turned on. Board photos sit in your gallery, so your gallery app may back them up.

## Nepali dates

Some college systems export `.ics` files with Bikram Sambat dates written as if they were English ones, which puts classes in the year 2083 AD. SkipWise converts these. If the file names a weekday, that wins over the date. On phones set to Nepal's time, Today and the holiday calendar show Bikram Sambat dates too. Month lengths are calculated, and match [medic/bikram-sambat](https://github.com/medic/bikram-sambat) for every month from 2000 to 2083 BS.

## Known limits

- Public holidays are calculated, not downloaded. They match the government's lists for 2082 and 2083 BS, but a later list can move a festival by a day, or add or drop a holiday. Eid isn't included. Holi and holidays only for the Kathmandu Valley or for women are named on Today but don't cancel classes.
- Reading a routine from a photo is rough. Expect to correct some classes.
- Board search reads printed and neat English writing. Messy handwriting and Nepali text usually won't be found.
- Version 1.3 and older can't update themselves. Install 1.4 from this page once, and later updates come through the app.
- Scanning QR codes with the camera uses Google Play services, which may need internet the first time.
- Some phones, Xiaomi among them, stop background apps to save battery, which can delay reminders. Today tells you when that happens, or when notifications are off, and opens the right setting.

## Build it

You need JDK 17 and the Android SDK (API 36). Android Studio sets both up for you.

```
./gradlew :app:assembleGithubDebug
./gradlew :app:testGithubDebugUnitTest :app:testPlayDebugUnitTest
```

There are two builds. `github` is the one on the releases page and updates itself. `play` is for Google Play, which doesn't allow that, so it leaves the updater out: `./gradlew :app:bundlePlayRelease`.

Written in Kotlin with Jetpack Compose, Room, AlarmManager and ML Kit. The skip calculations are in [Bunk.kt](app/src/main/java/app/skipwise/Bunk.kt) and [Plan.kt](app/src/main/java/app/skipwise/Plan.kt).

## Help out

Bug reports from real phones help most right now. So do `.ics` files from other colleges that don't import properly; remove teachers' names before posting one. If SkipWise saved you a trip to college, a star helps other students find it.

## Developer

Designed and built by **Dipesh Sapkota**, computer engineering student at IOE Thapathali. [Website](https://www.dipeshsapkota7.com.np/) · [GitHub](https://github.com/Dszae)

## Licence

[MIT](LICENSE). Use it, change it and share it, as long as you keep the copyright notice.
