# Release candidate verification

The paired checks used an API 36 emulator, a local CalendarContract account and an emery emulator running SDK 4.44 firmware. The phone ran a debug build of the official mobile app at tag `2.2.0.5`. Physical Bluetooth, motor strength, wrist readability and Android 17 installation on the target Pixel still require hardware.

| Check | Observation |
| --- | --- |
| Android instrumentation | All six tests passed on API 35 and API 37. On the paired API 36 image five passed and the test requiring the official app to be absent skipped. |
| Release upgrade | On API 36 and an API 37 Pixel 9 Pro emulator, installed a release-signed version-code 2 APK, seeded a calendar exclusion and three nondefault intervals, then installed version-code 3 over it with the same disposable signing key. The exclusion survived and Settings displayed 7 minutes, 42 seconds and 2 hours. |
| PBW installation and attribution | Opened the PBW in Android Downloads and approved the named companion permission. The official app’s My Apps screen displayed **event-alarm** and **MakeAwesomeHappen**. |
| Upcoming | Created 21 eligible events. The companion stored the earliest 20 in order and displayed the titles, times, limit and “Not sent” before the first exchange. Tapping a mixed account checkbox selected both calendars. |
| Synthetic reminder | The connected watch displayed **Test reminder**. Breaking the QEMU connection during the countdown produced **Test reminder expired**. A tap while offline produced **Watch disconnected**. Reconnection preserved the installation identity, picked up an offline calendar edit and allowed a fresh test. |
| Offline edit and reconnection | Cached **Old time**, returned to the watchface and disconnected. Moved its deadline 40 seconds earlier and renamed it **New time**. Reconnection reread the edit without manual sync or a foreground change. The revised alarm rang once. After dismissal the watchface stayed visible through the original deadline. |
| Reset | Replaced the watch emulator’s flash with a fresh SDK image while keeping the same phone, watch serial and companion data. The next session reported a different installation identifier and repopulated the cache. |
| Connected and offline delivery | With legacy PebbleKit and native Timeline reminders disabled, **Budget review** appeared on the green Event Alarm screen, with its start time and action icons. The phone recorded delivery and confirmation of **Design review**. After disconnecting the QEMU transport and signaling the emulated radio disconnect, **Design review** appeared on the same watch screen at its deadline. |
| Native Timeline | With both reminder systems enabled, the firmware’s “In 5 minutes” popup covered the Event Alarm screen. The event title alone cannot distinguish the two paths. The repeat run checked the event color, action bar and phone acknowledgement. |

For the deep-idle run both Android apps had battery exemptions. The phone screen was off and the emulator was unplugged. For a short countdown, the emulator’s minimum time to an alarm and both idle-alarm fuzz settings were temporarily set to zero. This allowed observation of Android’s `IDLE` state with device idle mode enabled before the exact alarm woke the phone. The original settings were restored after the run.

The [development commands](../../README.md#automated-verification) cover phone unit and instrumentation tests, native scheduling and worker logic, watchface wakeup, manual actions, full-cache delivery, cancellation while another app is foreground, and alarm contrast on all three supported displays.
