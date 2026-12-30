# Alarm layout and delivery checks

Tested on 2026-12-30 with Pebble SDK 4.44. The rendering tests used SDK emulators for Pebble 2 Duo, Round 2 and Time 2. Delivery tests used a separate Time 2 emulator paired over the official app's QEMU transport with Android 16 (API 36), Core Devices mobile app 2.2.0.5 and a local test calendar. All times below are UTC.

## Watch layout and controls

The SDK action bar owns the black strip and button icons. The content reserves the platform's action-bar width. An all-day date starts with “All day”, and the app measures the title before choosing a font. Each screenshot run started from the default watchface. The event had two additional reminder deadlines.

| Display | Timed event | 63-byte all-day title |
| --- | --- | --- |
| Pebble 2 Duo (144 × 168) | Two-line title, start time and both later reminders visible | Full all-day date, three title lines ending in an ellipsis, both later reminders visible |
| Pebble Round 2 (260 × 260) | Start, title and later reminders inside the circular screen | Full title and all-day date visible beside the curved action bar |
| Pebble Time 2 (200 × 228) | Start, title and later reminders visible | Full title and all-day date visible |

On Time 2, Select left the same alarm ringing. Up and Back each returned to the watchface and the alarm rang again after snooze. Down dismissed it. The automated Time 2 test also checks the two action icons, the empty middle slot, and dismissal across redelivery. These tests establish on-screen behavior. Physical vibration and Bluetooth behavior still need paired hardware.

## Deep Doze

The companion first synchronized an event with an alert at the event start. After the watch acknowledged that schedule, the test unplugged the emulated battery, turned off the screen, forced deep idle and verified `cmd deviceidle get deep` returned `IDLE`. It edited only the existing reminder row in Android's calendar provider, from zero to 15 minutes before the event. The new deadline was about 15 minutes away. This isolates change detection and watch delivery from Google or Outlook account sync.

For each phase, the test read the provider row, the Android job history and the companion's persisted acknowledgement for the exact reminder version. The watcher polled for acknowledgements once per second while awake and every five seconds during forced idle. Debug reads did not request a sync. Forcing idle across a deadline measures behavior under that condition, not the frequency of natural maintenance windows.

| UTC | Observation |
| --- | --- |
| 08:14:25.829 | The companion had the watch's acknowledgement for the original deadline (08:45:01). |
| 08:14:28.181 | The edited provider row was visible with the new deadline of 08:30:01. Android reported deep `IDLE`. |
| During idle | JobScheduler showed `CONTENT_TRIGGER` satisfied, `readyNotDozing: false`, and the content job waiting. |
| 08:30:01 | The default watchface remained visible. The revised alarm did not fire at its deadline. |
| 08:30:10 | The companion still held the original confirmed schedule. The test released forced idle and woke the phone. |
| Approximately 08:30:14 | Both the content job and periodic job started, according to JobScheduler history. |
| 08:30:28.021 | The companion had the watch's acknowledgement for the new version, about 27 seconds after deadline. The watch subsequently displayed the correct catch-up alarm. |

The content notification reached Android's scheduler. Deep idle held the job past the deadline. The post-wake interval included transport timeouts and retries; a second, older test companion was installed on the emulator and also attempted a launch after wake. Those seconds should not be used as a single-companion transport benchmark.

## Can sync leave the watchface visible?

**Yes for the official Calendar plugin's phone-side refresh and for native Timeline synchronization.** On the same paired emulators, the test stopped the Event Alarm companions, granted the official app calendar access, and subscribed to the real Calendar plugin from a temporary Android instrumentation test in the official app process. The official calendar syncer read the same provider. The phone stayed on its Android launcher. Both reminder times were in the future, isolating synchronization from the eventual reminder presentation.

| Operation | Measured result |
| --- | --- |
| Insert event and reminder | The plugin emitted the event title at 08:30:59. The official app recorded matching watch-sync hashes for the new pin and reminder by 08:31:23. |
| Edit title and change reminder from 10 to 15 minutes before start | The plugin emitted the revised title at 08:31:24. The watch-sync records matched the revised pin and the new reminder timestamp by 08:31:25. |
| Delete event | Both records were removed from the watch-sync tables by 08:31:30. The protocol logged successful deletes. |
| Foreground during all three operations | The default watchface was visible in four screenshots. Between the before/after log markers there were zero watch app-run-state starts, stops or requests. The Android launcher remained the resumed activity. |

The plugin measurement was a live **phone-side** subscription while its host process was running. A consumer's PebbleKit JS session follows the running watchapp. Subscribing to the plugin does not write into a closed C watchapp or arm its private wakeup. The Timeline measurement exercised the separate **phone-to-watch** path through the firmware's Pin and Reminder databases. The test checked the per-watch records, rather than treating a successful phone-side write as proof of delivery. [Calendar plugin](https://github.com/coredevices/mobileapp/blob/2.2.0.5/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/plugin/CalendarPlugin.kt) · [Watchapp companion lifecycle](https://github.com/coredevices/mobileapp/blob/2.2.0.5/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/connection/endpointmanager/CompanionAppLifecycleManager.kt#L158-L170) · [BlobDB delivery and acknowledgement](https://github.com/coredevices/mobileapp/blob/2.2.0.5/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/connection/endpointmanager/blobdb/BlobDB.kt#L400-L450)

**Implication for Event Alarm.** The current AppMessage transport needs a running Event Alarm session. If the watchface is active, the companion requests a watchapp launch. PebbleKit 2 also supports submitting native Timeline pins and reminders after permission checks, without that active-session requirement. Its immediate success response covers submission on the phone. A native Timeline reminder uses the firmware reminder screen; it does not automatically launch our custom alarm with repeated vibration, Up/Back snooze, Down dismiss, and auto-snooze. A transport replacement would need to demonstrate those behaviors and end-to-end acknowledgement. [Official PebbleKit 2 receiver](https://github.com/coredevices/mobileapp/blob/2.2.0.5/libpebble3/src/androidMain/kotlin/io/rebble/libpebblecommon/pebblekit/two/PebbleSenderReceiver.kt#L55-L121)

## Battery-exemption controls

Two additional runs changed the existing reminder in forced deep idle. Each started with an acknowledged baseline. The temporary allowlist entries were removed after use.

| Exemption | Observed result |
| --- | --- |
| Event Alarm Companion alone | JobScheduler reported `readyNotDozing: true` and ran the job. PebbleKit 2 reported repeated transport timeouts. The watch did not acknowledge the edit in 60 seconds of forced idle or the next 120 seconds after release. |
| Event Alarm Companion and the official Pebble app | The revised reminder was present in the provider at 08:35:32.151. By 08:35:32.200 the companion held the watch's acknowledgement and Android still reported deep idle. |

These controls suggest testing both processes on physical hardware before introducing a battery-exemption request. The paired tests used QEMU transport, a local calendar edit and forced idle. They did not measure cloud-calendar latency, physical Bluetooth behavior or the timing of natural maintenance windows. The paired transport trials used the earlier watch build with the same messaging protocol. The layout and control trials used the updated watch build.
## Repeating the delivery checks

Use a disposable local calendar and a paired emulator. Record the original battery settings and package allowlist before testing.

1. With the phone awake, create an event with an alert initially due at its start and verify that the companion received a watch acknowledgement. Choose a start about 30 minutes ahead.
2. Run `adb shell dumpsys battery unplug`, turn off the screen, then run `adb shell dumpsys deviceidle force-idle`. Verify `adb shell cmd deviceidle get deep` reports `IDLE`.
3. Edit the existing provider reminder from zero to 15 minutes using its row ID. Read the row back. Compare the content job's `CONTENT_TRIGGER` and `readyNotDozing` values in `adb shell dumpsys jobscheduler io.github.yrodiere.eventalarm` with the exact deadline acknowledged in the companion's debug `shared_prefs/watch.xml`. Observe the watch at the new deadline.
4. Release the override with `adb shell dumpsys deviceidle unforce`, wake the phone, and record the next job start and acknowledgement. Restore battery simulation with `adb shell dumpsys battery reset` and delete the test event.
5. For the separate native Timeline check, stop Event Alarm, grant the official app calendar access and start from the watchface. Insert, edit, and delete an event with a future reminder. Compare the official app's Pin and Reminder record hashes with the paired watch's sync rows. Capture the official app's protocol log continuously between markers to detect even brief app-run-state changes. Restore the original permissions and app state after the experiment.

## Phone-triggered delivery and offline cache

With the revised delivery path, the paired Time 2 stayed on the default watchface after two future reminders were added. The phone began in forced deep idle with both Android apps exempt. At the first deadline it opened Event Alarm for “Delivery rehearsal”. The companion recorded the watch’s acknowledgements for that reminder and the upcoming “Disconnected rehearsal” during the same session.

Before the second deadline, the test removed the QEMU transport, stopped both Android apps and set the emulated watch’s Bluetooth state to disconnected. The watch displayed “Disconnected rehearsal” from its cache. A separate connected run cancelled a future reminder and showed the default watchface after its former deadline. A synthetic five-second test also received a watch acknowledgement with Android calendar permission denied.

The Android instrumentation tests cover replacing and cancelling the exact phone alarm. The SDK emery regression covers a connected cache entry at its deadline and a subsequent phone trigger for that identity. The C test covers the connected and disconnected cache decisions. For the offline end-to-end check, use the paired emulator procedure above: remove the phone transport and set the watch’s simulated Bluetooth connection to disconnected. The SDK phone simulator keeps a transport open. These checks use emulated devices and a local calendar.
