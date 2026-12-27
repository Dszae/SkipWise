# SkipWise

An Android app that tells you whether you can afford to skip a class.

You import your college routine once. For every class, SkipWise works out your attendance and gives a straight answer: "You can skip 5 more" or "Go. Skip this and you're at 73%."

<p>
  <img src="docs/today.png" width="260" alt="Today's classes, each with an answer about skipping">
  <img src="docs/attendance.png" width="260" alt="Attendance percentage for each subject">
</p>

## Download

Get `SkipWise.apk` from the [latest release](../../releases/latest) and open it on your phone. It needs Android 8 or newer. Android will ask you to allow installs from your browser or file manager, because the app isn't on the Play Store.

## What it does

- Imports a routine from an `.ics` file or a photo, or lets you type it in. You check everything before it's saved.
- Reminds you 15 minutes before class, with the answer. When class ends it asks if you went, and you can reply from the notification.
- Counts theory and practical separately. Cancelled classes and holidays don't count.
- Files board photos under the class you're in, as albums in your phone's gallery (Android 10 or newer).

- Finds the best days to skip: the most days off in a row for the fewest classes, without dropping below your limit.
- Finds a day your whole group can skip, from QR codes you scan off each other's phones. It names whoever can't.
- Warns you when a day has more travel than class, or when a class is often cancelled.
- Searches the text on your board photos.
- Makes a weekly "damage report" picture to share.
- Shares your routine with classmates as a QR code.

SkipWise has no internet permission. Your college's own attendance record is still the one that counts.

## Nepali dates

Some college systems export `.ics` files with Bikram Sambat dates written as if they were English ones, which puts classes in the year 2083 AD. SkipWise converts these. If the file names a weekday, that wins over the date. Month lengths cover 2082 to 2085 BS and come from [medic/bikram-sambat](https://github.com/medic/bikram-sambat).

## Build it

You need JDK 17 and the Android SDK (API 35). Android Studio sets both up for you.

```
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Written in Kotlin with Jetpack Compose, Room, AlarmManager and ML Kit text recognition.

## Known limits

- Reading a routine from a photo is rough. Expect to correct some classes.
- Board search reads printed and neat English writing. Messy handwriting and Nepali text usually won't be found.
- Scanning QR codes uses Google Play services, which may need internet the first time.
- Some phones, Xiaomi among them, stop background apps to save battery, which can delay reminders. Turn off battery saving for SkipWise if that happens.
