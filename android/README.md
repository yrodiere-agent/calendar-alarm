# Android companion

This directory is reserved for the event-alarm companion. It will read reminders from Android's calendar provider and synchronize the watch schedule. The [core requirements](../specs/core/requirements.md) and [design](../specs/core/design.md) cover both components.

## Development checks

The Pebble Incus template targets Android API 36 and includes Gradle, the Android SDK, adb and a headless virtual phone named `pebble-phone`. On a KVM-enabled Linux instance, start it with `emulator -avd pebble-phone -no-window -no-audio -gpu software -no-snapshot`. Wait for `adb shell getprop sys.boot_completed` to return `1` before running instrumented tests. Use synthetic calendar-provider events for repeatable filter, reminder-edit and cancellation tests.

The first paired-device check should deliver one reminder with the watchapp closed, then move or cancel it while the phone is locked. Observe the actual watch screen during sync and verify which deadline rings. Check Google Calendar and Outlook separately on a phone that exposes their reminders to Android. The standalone Android and Pebble emulators do not establish this paired connection by themselves.
