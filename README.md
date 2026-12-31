# Calendar Alarm

Persistent calendar alarms for Android 15 or later and Pebble Time 2, Pebble Round 2, or Pebble 2 Duo. iPhone and older Pebbles are unsupported. This is a hobby project with no support service. If you need a fix, contributions are welcome. Reviews may take time.

Calendar Alarm is a Pebble watchapp for persistent, vibrating calendar reminders. The phone triggers connected alarms at their deadlines. During an alarm it refreshes the watch’s cache so subsequent reminders can ring offline. The watch schedules its own snoozes. The [Android companion](android/) reads calendar reminders and synchronizes them through the official Pebble mobile app. The developer connection can also send synthetic reminders.

## Install the Android companion with Obtainium

1. On your Android phone, [install Obtainium](https://obtainium.imranr.dev/).
2. In Obtainium, tap **Add App**. Paste `https://github.com/yrodiere/calendar-alarm` into the app source field.
3. Tap **Add**, then **Install**. If Android asks, allow Obtainium to install apps.
4. Open **Calendar Alarm Companion for Pebble** and grant calendar access. Keep Calendar Alarm in Obtainium to receive updates.

## Show upcoming events in Blockface

After a normal companion sync, select **calendar_alarm/event** in the Pebble mobile app’s favorite plugin sources. Choose the first through fifth occurrence, then **reminder** or **start**, and assign that favorite to a Blockface complication. Allow the watchface calendar access when prompted. Times use local 24-hour HH:MM. **title** is available to faces that display text.

Only events starting in the next 24 hours appear. Events are ordered by their next reminder. After the last reminder rings or is dismissed, its event keeps that reminder’s place until the event starts. The **start** field stays available and **reminder** becomes empty. Each completed sync replaces the agenda from the companion’s filtered calendar scan, including edits and cancellations. Between syncs, the plugin advances through the events already received.

When you open the Android companion, it checks the connected watchapp and may briefly open it. If the versions differ, use **Open GitHub release** at the top of Settings and download **calendar-alarm.pbw**.

To test a beta or release candidate, enable **Include prereleases** for Calendar Alarm in Obtainium. Download the PBW from the same GitHub tag and open it in the official Pebble app. The Pebble Appstore listing carries stable releases.

## Install from a release

Use Android 15 or later and a Pebble 2 Duo, Pebble Round 2, or Pebble Time 2. Open the [tagged releases](https://github.com/yrodiere/calendar-alarm/releases) and download the APK and PBW from the same tag. Open the APK and, if Android asks, allow the installer under **Install unknown apps**. Open the PBW in the official Pebble app and allow the companion to exchange messages. Open Calendar Alarm Companion for Pebble, grant Calendar access, then use **Test reminder** above the tabs to check the connection.

If you tested the earlier Event Alarm companion, remove it to prevent duplicate alerts. Install both Calendar Alarm packages, approve the new companion in the Pebble app, and reselect your calendars and settings. Android treats the renamed companion as a separate app.

For APK updates, add `https://github.com/yrodiere/calendar-alarm` as a GitHub source in Obtainium and grant Obtainium permission to install apps. Install the matching PBW from each release through the Pebble app. Installing a newer APK over the previous version keeps calendar selections and settings.

Maintainers can follow the [signed GitHub release instructions](android/README.md#configure-github-actions-for-releases) and the [Pebble Appstore submission steps](pebble/appstore/README.md).

## Development

Pebble Time 2 (2026), called `emery` in the Pebble SDK, is the primary target. The PBW also includes Pebble 2 Duo (`flint`) and Pebble Round 2 (`gabbro`). Calendar Alarm Companion for Pebble requires Android 15 or later.

```sh
cd pebble
pebble build
pebble install --emulator emery --vnc
```

See the [verification skill](.agents/skills/pebble-verify/SKILL.md) for logs, screenshots and interaction checks, and the [Pebble SDK documentation](https://developer.repebble.com/) for the C API.

### Try a reminder

With the watchapp open in the emery emulator, run:

```sh
deadline=$(($(date +%s) + 60))
pebble send-app-message --emulator emery --vnc --uint 0=1 1=42 2=$deadline --string '3=Project review'
```

Press Back to leave the app. At the deadline the watch should open the alarm. While ringing, Up or Back snoozes, Down dismisses, and Select has no effect. An unanswered alarm snoozes after 30 seconds. After snooze or dismissal, the next already-due alarm appears immediately. Otherwise the watch returns directly to the watchface.

Key 13 marks an upcoming reminder as an offline fallback. At its cached deadline, a connected watch defers to the phone’s current calendar. A watch worker monitors disconnection and opens an offline alarm without disturbing another watchapp at connected cache deadlines. The cache acknowledgement requires the worker to respond. Key 14 authorizes a live ring for the original reminder identity, including when delivery crosses a second boundary.

The numeric message keys are declared in [package.json](pebble/package.json). Version 1 accepts unsigned 32-bit integers. Each reminder has a nonzero occurrence ID shared by its reminders, a Unix timestamp in seconds, and a title of up to 63 UTF-8 bytes. Optional key 15 carries the occurrence end for catch-up. A watch acknowledgement reports its current offline capacity in key 16. The companion includes the event start for display and sends the all-day flag only for all-day events. With an event start present, an omitted flag means timed, including when updating a previously all-day event. Repeating an update with the same ID and timestamp updates its title. To cancel a pending reminder, send the same keys 0–2 with `--uint` and include `4=1`. To reschedule, cancel the old deadline and send the new one. To configure snooze, unanswered timeout and catch-up in seconds, send keys 0, 5, 6 and 7 together. Their defaults are 600, 30 and 43200.

The watch has 24 shared reminder slots and eight additional slots reserved for live alarms. The watch packs handled deadlines separately, keeping the latest per occurrence. History entries can be reused after seven days. If the history pages fill, the watch retains the original handled rows. The receiver currently logs a full store on the watch. The companion retries unconfirmed changes. Each watch acknowledgement covers one update.

## Automated verification

Run these commands from the repository root. The Android emulator test needs a disposable API 36 emulator visible to adb. It creates and removes a local calendar. The emery test needs Pebble SDK 4.44, a disposable emery emulator on the default watchface, Tesseract with English data, and Python with Pillow. It installs the built PBW and records screenshots under `/tmp/calendar-alarm-emery-test` or `$TEST_ARTIFACTS`.

```sh
cc -std=c99 -Wall -Werror tests/reminder.c -o /tmp/reminder-test && /tmp/reminder-test
cc -std=c99 -Wall -Werror -Itests/worker tests/worker/cache_test.c -o /tmp/cache-test && /tmp/cache-test
gradle -p android assembleDebug testDebugUnitTest
gradle -p android connectedDebugAndroidTest
(cd pebble && pebble build) && uv run --with pillow python tests/emery.py
"$(dirname "$(readlink -f "$(command -v pebble)")")/python" tests/foreground.py
"$(dirname "$(readlink -f "$(command -v pebble)")")/python" tests/capacity.py
uv run --with pillow python tests/colors.py
```

The phone encoder and emery test share a wire-format fixture. The emulator test moves its timestamps to a live deadline, reads the alarm title from the screen, presses Down, and checks the watchface after dismissal and redelivery. GitHub Actions runs these checks on pull requests and pushes to main.

## Contributing

This is a hobby project. Issues and pull requests are welcome, though replies and reviews may take time. Feel free to fork it and take it in your own direction.

Licensed under the [Apache License, Version 2.0](LICENSE).
