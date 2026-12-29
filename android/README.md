# Android companion

This directory is reserved for the event-alarm companion. It will read reminders from Android's calendar provider and synchronize the watch schedule. The [core requirements](../specs/core/requirements.md) and [design](../specs/core/design.md) cover both components.

## Development checks

Use an Android emulator or test phone with synthetic calendar events to verify filtering, reminder edits and cancellations.

The first paired-device check should deliver one reminder with the watchapp closed, then move or cancel it while the phone is locked. Observe the actual watch screen during sync and verify which deadline rings. Check Google Calendar and Outlook separately on a phone that exposes their reminders to Android. The standalone Android and Pebble emulators do not establish this paired connection by themselves.
