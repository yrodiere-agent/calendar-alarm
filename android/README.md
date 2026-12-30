# Android companion

Calendar Alarm reads the Android calendar provider and sends upcoming reminders to the C watchapp. Install the matching PBW through the official Pebble Android app, install the companion APK, then open Calendar Alarm Companion for Pebble on the phone and grant calendar access. During PBW installation, allow “Exchange messages with io.github.yrodiere.calendaralarm”. The companion shows sync status and settings for visible calendars, attendance, availability, all-day or timed events, and alarm intervals. Google or Outlook events must be present in Android’s calendar provider.

On foreground launch, Android asks whether to exempt the companion from battery optimization. Settings shows the current status and lets you request the exemption again if you decline. This helps the companion sync calendar edits while the phone is idle.

The companion requires Android 15 (API 35) or later and targets Android 17 (API 37).

## Build and install a development pair

From the repository root with Pebble SDK 4.44, Android SDK 37, Build Tools 36.0.0 and Gradle 9.9.2:

```sh
(cd pebble && pebble build)
gradle -p android assembleDebug
adb install -r android/build/outputs/apk/debug/calendar-alarm-companion-debug.apk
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

Open the PBW from Downloads in the Android Files app. Complete the Pebble app’s onboarding. During installation, allow the PebbleKit 2 permission for the named Calendar Alarm companion. For a regression check, disable Legacy PebbleKit under Settings → Phone → Apps before testing. Check that the companion reports watch confirmation.

With the Android screen asleep, moving an imminent reminder left the watchface visible at the old deadline and opened Calendar Alarm at the revised deadline. In a separate run, deleting a scheduled event cleared the confirmed schedule and left the watchface visible past its former deadline. These checks used synthetic events in the Android calendar provider. Physical Bluetooth pairing, vibration, and account-backed Google and Outlook calendars require separate verification.

The companion currently synchronizes deadlines in the next 24 hours plus the configured catch-up window, scanning event starts up to 31 days away. Provider-default offsets without a concrete reminder time require a resolved CalendarAlerts row. The watch has 24 shared slots plus eight additional slots reserved for live alarms. A full watch store leaves the sync unconfirmed. The phone sets an exact alarm for the next eligible deadline. Routine sync probes an already-open watchapp and leaves the current screen visible. At ring time the phone can open Calendar Alarm, deliver the alarm first and refresh its offline cache during the same session.

The official app can also show its own Timeline reminder for the same event. In paired-emulator testing the firmware popup covered the Calendar Alarm screen. To keep calendar pins and use Calendar Alarm for alerts, leave **Settings → Phone → Calendar → Enable Calendar** on and turn off **Calendar Reminders** in the official app.

## Configure GitHub Actions for releases

1. In 1Password, create a vault named **Calendar Alarm Releases**. Add a **Password** item named **Calendar Alarm signing** and generate a password.
2. Create a 1Password service account with **read** access to that vault only. Copy its token. [Create a service account](https://developer.1password.com/docs/service-accounts/get-started/)
3. On your computer, sign in to the GitHub CLI as a repository administrator. With a JDK installed, run `scripts/setup-release-signing` from the checkout. Enter the **signing password** at the first prompt and the **service-account token** at the GitHub prompt. The helper sets the public certificate fingerprint and the environment secret `OP_SERVICE_ACCOUNT_TOKEN`.
4. Attach the printed **release.p12** file to the **Calendar Alarm signing** item with the field name **release.p12**. The tagged workflow reads the attachment and password from that item. [Attach a file](https://support.1password.com/files/) · [1Password CLI file references](https://developer.1password.com/docs/cli/reference/commands/read)

If you used the earlier GitHub-only setup, reuse its keystore and password. After the first successful vault-backed release, remove the obsolete environment secrets `CALENDAR_ALARM_KEYSTORE_BASE64`, `CALENDAR_ALARM_KEY_ALIAS`, `CALENDAR_ALARM_STORE_PASSWORD` and `CALENDAR_ALARM_KEY_PASSWORD`. Keep the fingerprint variable. To rotate the service-account token, replace `OP_SERVICE_ACCOUNT_TOKEN` in the GitHub **release** environment.

After the release commit lands on main and its checks pass, push its version tag (for example, `v1.2.0`). GitHub Actions signs the APK and publishes both installers automatically. Future releases reuse the key. If setup is interrupted, rerun the command with the same password. To restore on another machine, put the backed-up file at `${XDG_DATA_HOME:-$HOME/.local/share}/calendar-alarm/release.p12` first.

If you already distributed a signed APK with the **Calendar Alarm** application ID, use its existing signing key for updates. The helper uses a PKCS12 keystore with alias `calendar-alarm` and a shared key/store password.
