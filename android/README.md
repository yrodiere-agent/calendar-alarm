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

The companion currently synchronizes deadlines in the next 24 hours plus the configured catch-up window, examining the next 200 non-ended occurrences with reminders on selected visible calendars in start order. Provider-default offsets without a concrete reminder time require a resolved CalendarAlerts row. The watch has 24 shared slots plus eight additional slots reserved for live alarms. A full watch store leaves the sync unconfirmed. The phone sets an exact alarm for the next eligible deadline. Routine sync probes an already-open watchapp and leaves the current screen visible. If an edit or cancellation makes a previously confirmed future reminder stale, the companion may briefly open Calendar Alarm to correct that watch’s offline cache, then close it. A watch disconnected before the correction arrives can still ring its last confirmed version. At ring time the phone can open Calendar Alarm, deliver the alarm first and refresh its offline cache during the same session.

The official app can also show its own Timeline reminder for the same event. In paired-emulator testing the firmware popup covered the Calendar Alarm screen. To keep calendar pins and use Calendar Alarm for alerts, leave **Settings → Phone → Calendar → Enable Calendar** on and turn off **Calendar Reminders** in the official app.

## Configure GitHub Actions for releases

### Generate the Android signing key once

In 1Password, create a vault named **Calendar Alarm Releases**. Add a **Password** item named **ANDROID_SIGNING** and generate a password in its built-in password field.

On your computer, open a terminal in a private directory outside the checkout. With a JDK installed, run the following command and paste the saved password at the keystore prompts. This generates a new random signing key and protects it with that password. Keep the resulting file for every update. If you already distribute Calendar Alarm, reuse its original signing key.

```sh
umask 077
keytool -genkeypair -storetype PKCS12 -keystore release.p12 \
  -alias calendar-alarm -keyalg RSA -keysize 3072 -validity 10000 \
  -dname "CN=yrodiere"
```

Attach **release.p12** to the **ANDROID_SIGNING** item with the field name **release.p12**. [Attach a file in 1Password](https://support.1password.com/files/)

### Connect the release environment

1. Create a 1Password service account with **read** access to **Calendar Alarm Releases** only. Copy its token. [Create a service account](https://developer.1password.com/docs/service-accounts/get-started/)
2. In the GitHub repository, open **Settings → Environments** and create an environment named **release**. Under **Deployment branches and tags**, choose **Selected branches and tags** and add both a **branch** rule for `main` and a **tag** rule for `v*`.
3. Under **Environment secrets**, add `OP_SERVICE_ACCOUNT_TOKEN` with the service-account token.

After the release commit lands on `main` and its checks pass, open **Actions → Publish Calendar Alarm → Run workflow**. Select **main**, enter the version without the `v` (for example, `1.2.0`), and click **Run workflow**. After packaging succeeds, the workflow tags the exact commit it built and publishes both installers. You can also start the release by pushing a tag such as `v1.2.0`. The tag sets the version displayed by Android and in the Pebble bundle. Use `vMAJOR.MINOR` or `vMAJOR.MINOR.PATCH`. Pebble firmware stores major and minor as bytes (0–255). The Android version code reserves four digits for the patch (0–9999). An omitted patch counts as zero, so use only one spelling for a given release. Increase the numeric version for each update. Append `-beta` for a GitHub prerelease (for example, `1.3.0-beta`). Each numeric version allows one beta. Increase the numeric version for successive betas. The PBW uses the numeric portion. If the stable PBW differs from the beta, use a fresh numeric version for stable too. Android reserves adjacent codes for beta and stable, in that order. Ordinary development builds use 0.0.0.

GitHub Actions retrieves the keystore and password, signs the APK, verifies its signature, and publishes the APK and PBW together.
