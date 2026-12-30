# Android companion

Event Alarm reads the Android calendar provider and sends upcoming reminders to the C watchapp. Install the matching PBW through the official Pebble Android app, install the companion APK, then open Event Alarm Companion for Pebble on the phone and grant calendar access. During PBW installation, allow “Exchange messages with io.github.yrodiere.eventalarm”. The companion shows sync status and settings for visible calendars, attendance, availability, all-day or timed events, and alarm intervals. Google or Outlook events must be present in Android’s calendar provider.

On foreground launch, Android asks whether to exempt the companion from battery optimization. Settings shows the current status and lets you request the exemption again if you decline. This helps the companion sync calendar edits while the phone is idle.

The companion requires Android 15 (API 35) or later and targets Android 17 (API 37).

## Build and install a development pair

From the repository root with Pebble SDK 4.44, Android SDK 37, Build Tools 36.0.0 and Gradle 9.9.2:

```sh
(cd pebble && pebble build)
gradle -p android assembleDebug
adb install -r android/build/outputs/apk/debug/event-alarm-companion-debug.apk
```

The watch bundle is `pebble/build/pebble.pbw`. The debug APK is for development. Keep the same signing key when testing upgrades.

## Verify the calendar path

Create a timed event in a visible Android calendar with two alert reminders. Set the first deadline a few minutes ahead. Check for watch confirmation on the phone, let the watch return to its watchface and wait for the first alarm. Check the title, event start, next reminder and button actions. Repeat after moving the reminder and after deleting the event before it rings. Repeat with the phone locked and test Google and Outlook separately on a paired device.

### Direct emulator test with the official phone app

Tested with an Android 36 emulator, a debug build of the [upstream Pebble app tagged 2.2.0.5](https://github.com/coredevices/mobileapp/tree/2.2.0.5), and an emery emulator running PebbleOS 4.44.3. This combination supports a direct QEMU protocol connection. Start a dedicated watch emulator with its Pebble protocol serial port listening on localhost and no phone simulator attached to that port. For this tag, use the protocol port (the first TCP serial port after the null UART). Newer upstream builds may use the serial console instead.

With the protocol port listening on host port 12345, install and start the upstream app on Android, then attach the watch:

```sh
adb reverse tcp:12345 tcp:12345
adb shell am broadcast -a coredevices.coreapp.ADD_QEMU_WATCH \
  -n coredevices.coreapp/coredevices.coreapp.debug.QemuSetupReceiver \
  --es host 127.0.0.1 --ei port 12345
adb push pebble/build/pebble.pbw /sdcard/Download/
```

Open the PBW from Downloads in the Android Files app. Complete the Pebble app’s onboarding. During installation, allow the PebbleKit 2 permission for the named Event Alarm companion. For a regression check, disable Legacy PebbleKit under Settings → Phone → Apps before testing. Check that the companion reports watch confirmation.

With the Android screen asleep, moving an imminent reminder left the watchface visible at the old deadline and opened Event Alarm at the revised deadline. In a separate run, deleting a scheduled event cleared the confirmed schedule and left the watchface visible past its former deadline. These checks used synthetic events in the Android calendar provider. Physical Bluetooth pairing, vibration, and account-backed Google and Outlook calendars require separate verification.

The companion currently synchronizes deadlines in the next 24 hours plus the configured catch-up window, scanning event starts up to 31 days away. Provider-default offsets without a concrete reminder time require a resolved CalendarAlerts row. The watch has 24 shared slots plus eight additional slots reserved for live alarms. A full watch store leaves the sync unconfirmed. The phone sets an exact alarm for the next eligible deadline. Routine sync probes an already-open watchapp and leaves the current screen visible. At ring time the phone can open Event Alarm, deliver the alarm first and refresh its offline cache during the same session.

## Package a release

Use the development tool versions above. Set `EVENT_ALARM_KEYSTORE` and `EVENT_ALARM_KEY_ALIAS` for the maintained release signing key. Supply `EVENT_ALARM_STORE_PASSWORD` and `EVENT_ALARM_KEY_PASSWORD` through the local secret environment. From the repository root, run `scripts/package-release /path/to/new-output-directory`. It builds the PBW, signs the release APK, verifies its signature and prints the signing certificate fingerprint. Check the fingerprint against the prior release. Attach both resulting files to the same GitHub release tag after paired-device acceptance.

The official app can also show its own Timeline reminder for the same event. In paired-emulator testing the firmware popup covered the Event Alarm screen. To keep calendar pins and use Event Alarm for alerts, leave **Settings → Phone → Calendar → Enable Calendar** on and turn off **Calendar Reminders** in the official app.
