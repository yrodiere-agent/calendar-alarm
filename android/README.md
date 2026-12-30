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

## Package a release

For v1.2.0, use the same private key that signed any previously distributed APK you want to update in place. Compare its SHA-256 certificate fingerprint with the one from the prior APK:

```sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs previous.apk
keytool -list -v -keystore /path/to/existing-keystore -alias your-alias
```

For a first release with no existing release key, create one on your own machine. This Bash example prompts for the keystore password. Keep the keystore outside the checkout, back it up privately and save the password in your password manager. Future updates depend on both.

```bash
umask 077
export CALENDAR_ALARM_KEYSTORE="$HOME/.local/share/calendar-alarm/release.p12"
export CALENDAR_ALARM_KEY_ALIAS=calendar-alarm
mkdir -p "$(dirname "$CALENDAR_ALARM_KEYSTORE")"
keytool -genkeypair -storetype PKCS12 -keystore "$CALENDAR_ALARM_KEYSTORE" \
  -alias "$CALENDAR_ALARM_KEY_ALIAS" -keyalg RSA -keysize 3072 -validity 10000 \
  -dname "CN=yrodiere"
```

From the repository root, with the development tools above installed, package the pair. For an existing keystore, set the path and alias to its actual values first. This example uses the same password for the key and PKCS12 store.

```bash
read -rsp 'Keystore password: ' CALENDAR_ALARM_STORE_PASSWORD; echo
export CALENDAR_ALARM_STORE_PASSWORD
export CALENDAR_ALARM_KEY_PASSWORD="$CALENDAR_ALARM_STORE_PASSWORD"
scripts/package-release "$PWD/../calendar-alarm-v1.2.0"
unset CALENDAR_ALARM_STORE_PASSWORD CALENDAR_ALARM_KEY_PASSWORD
```

The script verifies the APK and prints its certificate fingerprint. Record that fingerprint for future releases. Attach the APK and PBW from the output directory to the same GitHub release. Android requires the installed APK and its update to share a signing identity. Moving from a debug build with a different signature requires uninstalling the debug app first, which removes its local settings. [Android app signing](https://developer.android.com/studio/publish/app-signing)

The official app can also show its own Timeline reminder for the same event. In paired-emulator testing the firmware popup covered the Calendar Alarm screen. To keep calendar pins and use Calendar Alarm for alerts, leave **Settings → Phone → Calendar → Enable Calendar** on and turn off **Calendar Reminders** in the official app.

### Configure GitHub Actions for releases

Create a GitHub Actions environment named `release` in the upstream repository under **Settings → Environments**. Restrict its deployment tags to `v*`. From your local checkout of the upstream repository, load the keystore path, alias and passwords as described above, then set the four environment secrets:

```bash
base64 < "$CALENDAR_ALARM_KEYSTORE" | gh secret set CALENDAR_ALARM_KEYSTORE_BASE64 --env release
for name in CALENDAR_ALARM_KEY_ALIAS CALENDAR_ALARM_STORE_PASSWORD CALENDAR_ALARM_KEY_PASSWORD; do
  printf '%s' "${!name}" | gh secret set "$name" --env release
done
unset CALENDAR_ALARM_STORE_PASSWORD CALENDAR_ALARM_KEY_PASSWORD
```

Set the environment **variable** `CALENDAR_ALARM_CERT_SHA256` to the certificate’s SHA-256 fingerprint from `keytool -list -v`. The workflow accepts either case, with or without colons. Keep an independent backup of the keystore and its credentials.

Once the release commit is on main and its checks pass, tag that commit `v1.2.0` and push the tag to the upstream repository. The release workflow checks both version names, builds both packages, verifies the APK against your fingerprint, and publishes them together. Pull-request builds use a debug signature and do not use the release environment.
