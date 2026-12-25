# Todoloo

A day-first todo app for Android. It opens on Today, every task belongs to a day, and
setting a day or a reminder takes one tap.

<p>
  <img src="docs/screenshots/today.png" alt="Today: the tasks for the day in one panel" width="240">
  <img src="docs/screenshots/adding.png" alt="Adding a task with day and reminder chips" width="240">
  <img src="docs/screenshots/detail.png" alt="The task detail sheet" width="240">
</p>

- **Private.** No account, no sync, no network permission. The app never sends tasks
  anywhere by itself.
- **Days first.** Today shows what is due, plus anything unfinished from earlier days,
  tagged "from Fri".
- **One-tap scheduling.** Type a task, tap a day chip, a time chip and a list chip.
- **Also:** lists, reminders with Done and Snooze, recurring tasks, subtasks, notes, and
  backup to one JSON file.

Android 8.0 or later.

## Install

Todoloo is not in an app store; you install it from a file.

1. On the phone, open the [latest release](../../releases/latest) and download
   `todoloo-0.1.0.apk`.
2. Open the file. If Android asks whether your browser may install apps, allow it.
3. Tap **Install**. If Play Protect warns about an unknown developer, install anyway.

To update, install the newer file over the old one. Your tasks stay.

## Using it

- **Days:** tap a day key to see that day, or the calendar key for any date. Back
  returns to Today. In the calendar, swipe sideways to change the month; dots in the
  colours of the lists mark the days with open tasks, grey for a task without a list.
- **Add:** type in the bar at the bottom and pick a day, a reminder and a list from the
  chips. A new task goes to the list being shown (Home on All) unless another is picked.
- **Finish:** tap the circle. A short sound plays with it, unless the phone is silent or on
  vibrate, or the sound is switched off in Settings.
- **Subtasks:** listed under their task, each with its own circle. In the task, type one
  and press Enter for the next; the plus beside a subtask adds one under it, two levels in
  all. Ticking a subtask ticks the ones under it, but never finishes the task.
- **Edit:** tap a task for its subtasks, day, reminder, repeat, list and notes. A daily
  repeat can end after a chosen number of days, missed days included.
- **Postpone:** swipe a task right to move it to tomorrow, or on a later day to the day
  after that one.
- **Delete:** swipe a task left, or tap **Delete task** while editing it. Deleting a
  repeating task that is not finished ends the repeat.
- **Undo:** shows for a few seconds after finishing, postponing or deleting a task.
- **Reorder:** hold a task and drag it to another place. A new task goes last. Today, the
  lists and All share one order, but a list and All keep tasks with a day sorted by day.
  A subtask is dragged the same way among those beside it, and takes the ones under it along.
- **Lists:** Today opens on Home. The round keys at the top switch to another list or to
  All, and a small number on a key counts the open tasks it has that day. A task can also
  have no list: it is seen, and counted, in All. **Edit** on a list's own screen changes its
  name and colour.
- **Without a day:** such a task waits in its list. The list key beside the calendar key
  opens the lists with everything in them.
- **Add to calendar:** in a task with a day. The phone's calendar app opens with the title,
  time, notes and subtasks filled in, to be saved there. The repeat is not included.
- **Clean-up:** finished tasks are deleted for good 90 days after they were finished, or
  after 30 days, 1 year or never. Nothing is deleted before that was chosen, in Settings or
  when the app asks because tasks are old enough; after an import it is chosen anew. Tasks
  without a day are kept.
- **Settings:** on the Lists screen. Preset reminder times, how long finished tasks are
  kept, the finish sound, backup, and whether reminders can fire on time.

## Reminders

A reminder fires at its time, even when the app is closed or the phone has restarted.
The notification offers **Done** and **Snooze 1 hour**.

If a reminder does not arrive, open Settings in the app: it names the problem and links
to the phone setting that fixes it. On phones with a strict battery manager, set
Todoloo's battery use to "Unrestricted". After a force-stop, open the app once so it
can set its alarms again.

## Backup

Settings > Export backup writes one JSON file wherever you choose. Import backup
**replaces everything** in the app with that file, after asking. Android's cloud backup
is off for this app, so the export is the only backup.

## Privacy

Four permissions: notifications, exact alarms (two, for different Android versions), and
starting after a restart to set the alarms again. No network access, no analytics, no
third-party services.

"Add to calendar" needs no permission: it hands that one task to the calendar app, which
may sync what is saved in it.

## Build

Needs JDK 17 or newer and the Android SDK (platform 37.2, build tools 36.0.0), with the
SDK path in `local.properties` or `ANDROID_HOME`.

```
./gradlew testDebugUnitTest assembleDebug
```

`./gradlew assembleRelease` signs the build only if it finds a keystore and a
`signing.properties` file in the folder named by `TODOLOO_SIGNING_DIR` (default:
`todoloo-signing` in your home folder). Keep both out of the repository.

Kotlin and Jetpack Compose in one module, with no Material library: `domain` (rules),
`data` (Room, backup), `reminders` (alarms, notifications), `ui` (components, screens).

## Licence

[MIT](LICENSE). The typeface is
[Hanken Grotesk](https://fonts.google.com/specimen/Hanken+Grotesk), under the
[SIL Open Font Licence](licenses/HankenGrotesk-OFL.txt). The finish sound was made for
Todoloo and is under the MIT licence too.
