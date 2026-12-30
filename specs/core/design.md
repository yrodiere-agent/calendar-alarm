# Calendar alarm design discussion

## Calendar data for CORE-001 and CORE-002

Pebble's Android integration reads event instances and alert/default reminder offsets through Android CalendarContract. Google and Outlook are both in scope when their events and reminders are present in that provider. Device verification is pending. The built-in Calendar plugin respects Pebble's enabled calendars, but publishes only the calendar name and event details. Instance IDs are list positions. Two calendars with the same name cannot reliably be distinguished, and a reordered list cannot identify a previously scheduled reminder. The feed also defaults to ten events over a seven-day window. [Android calendar reader](https://github.com/coredevices/mobileapp/blob/master/libpebble3/src/androidMain/kotlin/io/rebble/libpebblecommon/calendar/AndroidSystemCalendar.kt) and [Calendar plugin](https://github.com/coredevices/mobileapp/blob/master/libpebble3/src/commonMain/kotlin/io/rebble/libpebblecommon/plugin/CalendarPlugin.kt).

Use an Android companion reading CalendarContract with calendar permission for the first release. Exposing reminder times and stable identifiers in the official plugin is a separate upstream task. The [Arc View companion](https://github.com/lnbot/arc-view-companion) syncs events to its own watchface; its documented interface does not establish a reusable reminder feed. Use Android calendar visibility as the initial selection unless Pebble provides a supported selection API. Store user exclusions by provider calendar ID so identically named calendars can be selected independently.

For the MVP, request `READ_CALENDAR` at runtime. Query visible calendars, expanded event instances and their associated alert reminder rows. For an explicit minute offset, subtract that offset from the occurrence start instant. An occurrence without a reminder row contributes no deadline. The emulator fixture exercises explicit offsets and an event with no reminder. Check the companion under its own permission grant as the earlier shell query exercised provider data only. [Android Calendar Provider](https://developer.android.com/identity/providers/calendar-provider).

## Watch scheduling for CORE-003 and CORE-004

The firmware alarm service adjusts its timer when the next alarm changes and schedules snoozes separately. Its alarm popup provides a reference for watch interaction. [Alarm service](https://github.com/coredevices/PebbleOS/blob/main/pebble/apps/common/services/alarms/alarm.c) and [alarm popup](https://github.com/coredevices/PebbleOS/blob/main/pebble/apps/common/popups/alarm_popup.c).

Proposed design: persist upcoming reminder deadlines and snoozes on the watch, arm a public Wakeup for the earliest deadline, deliver the armed reminder on wakeup, then arm the next deadline. This avoids exhausting the eight-wakeup quota and can deliver cached alarms while disconnected. The SDK also documents a one-minute scheduling conflict window, so closely spaced deadlines need an explicit delivery policy. [Wakeup API](https://developer.repebble.com/docs/c/Foundation/Wakeup/).

Use PebbleKit 2 and AppMessage to send changes to the watchapp's private schedule. The official Calendar plugin refreshes on the phone and native Timeline can sync pins and reminders without opening a watchapp. Native Timeline presents a firmware reminder. Keep the watchapp’s own wakeup and acknowledgement path for persistent vibration, configurable snoozes and dismissal. A future background transport must preserve those behaviors. [Paired-emulator observations](verification-2026-12-30.md)

Use Android calendar change notifications to trigger a fresh query. Evaluate a [content URI-triggered job](https://developer.android.com/reference/android/app/job/JobInfo.TriggerContentUri) for changes while the companion process is absent. Reconcile on reconnect and use periodic phone work as a fallback. Android may defer background jobs. Measure edit-to-watch latency on a locked phone, including reminder-only edits and deletions. Query far enough back to cover the configured catch-up window and reconcile with persisted handled reminders before ringing.

Compare the revised schedule with the last acknowledged watch schedule. Prefer a supported background delivery path if one can be verified on emery. Verify it by editing an imminent reminder while another app is visible, checking both that the screen stays on that app throughout sync and that the revised alarm fires. The documented worker API excludes AppMessage, so a worker alone cannot receive the proposed phone update. [Background worker guide](https://developer.repebble.com/guides/events-and-services/background-worker/).

As a fallback, if a near-term wakeup needs adding, moving or cancelling, request a watchapp launch and exchange the revision when the app signals readiness. Acknowledge after persisting and rearming, and retry the latest pending revision on reconnection. Batch nonurgent changes ahead of their deadlines. Bound the sync handshake so a failed exchange also releases the foreground. Apply auto-close only to a session opened for sync. Verify on emery that the launch and handshake can be distinguished from manual use, including when event-alarm was already open. PebbleKit 2 provides an explicit watchapp launch. Verify foreground interruption and delivery latency on emery before settling the urgency threshold. Cached reminders continue to fire offline; a disconnected watch cannot apply an edit until delivery.

## Packaging and distribution for CORE-005

Keep the Android companion in `android/` alongside the existing Pebble project. Shared behavior belongs in the core requirements. A change to the phone/watch protocol can then ship with both implementations and a common verification scenario. Account for version skew when users update one device first. The [deferred upstream proposal](../pebble-calendar-plugin/proposal.md) has its own scope.

Google Play charges a one-time US$25 publisher registration fee. The main F-Droid repository requires inclusion review, including source, license and build checks. Both conditions trigger the next choice in CORE-005. [Play Console registration](https://support.google.com/googleplay/android-developer/answer/6112435?hl=en) and [F-Droid inclusion policy](https://f-droid.org/en/docs/Inclusion_Policy/).

Plan tagged GitHub Releases with a consistently signed companion APK, a compatible PBW and watch installation instructions. Link the release source for Obtainium to track APK updates. Users install the PBW through the Pebble mobile app. Verify both installation paths and an APK upgrade before the first release. [Obtainium](https://obtainium.imranr.dev/).

Keep the Android application ID, release signing identity and watchapp UUID stable. Increase the APK version code on upgrades. The maintainer needs access to a recoverable release signing key and permission to publish release assets. Before tagging the first release, test the APK-to-APK upgrade with two release-signed builds and install the matching PBW from a phone without developer tooling. Document the install-source permission for the chosen APK installer and verify the installation path on the intended Android version and region. Android’s developer verification rollout can affect installation on certified devices. [Android app signing](https://developer.android.com/studio/publish/app-signing), [Android versioning](https://developer.android.com/studio/publish/versioning), [Android developer verification](https://developer.android.com/developer-verification) and [Obtainium release sources](https://github.com/ImranR98/Obtainium).

## Attendance filtering for CORE-006

Classify each occurrence using the calendar user's own response. An invitation awaiting a reply and a personal appointment are separate cases, so disabling unanswered invitations can preserve personal reminders. Providers can omit attendance data. Use the no-known-response group when the companion cannot establish invitation or response status. Verify personal appointments and unanswered invitations from both Google Calendar and Outlook on Android. [Android attendance statuses](https://developer.android.com/reference/android/provider/CalendarContract.AttendeesColumns).

Proposed defaults for review include every attendance group except declined and all values for duration type and availability. Classify missing or unrecognized availability as unknown so users can choose how to handle it.

## Automated regression testing for CORE-001 through CORE-005

Add repeatable tests alongside each implemented MVP behavior. Give each check a documented, noninteractive command that runs locally and in GitHub Actions, asserts an observable result and exits with a failure when that result differs. Routine verification should run unattended without an AI session, calendar account or paired watch.

Run fast tests and builds on pull requests and pushes to main. Exercise the production scheduling logic with a controllable clock for reminder offsets, cancellations, dismissal and duplicate suppression. Use shared phone/watch message fixtures to catch incompatible protocol changes. Keep the existing all-target Pebble build and add the companion build when the Android project exists.

Use emulator tests where the platform supplies part of the behavior. On Android, seed a disposable visible calendar with an alert and an event without a reminder, then edit and cancel an event and assert the resulting schedule. On emery, exercise a scheduled wakeup with the watchapp closed, dismiss the alert with a simulated button press and assert that it stays dismissed. Run reliable, bounded emulator checks in Actions for affected changes. Run slower checks on a schedule or before releases when their cost makes per-change runs impractical. Capture logs and relevant screenshots on failure so diagnosis can begin without rerunning the scenario.

Use the paired Pixel 9 Pro and Pebble Time 2 for release acceptance and changes that affect real-device behavior, particularly official-app transport while the phone is locked, physical vibration and installation of release artifacts. This keeps hardware checks focused on what the independent emulators cannot establish.

## Implemented companion transport for CORE-001 through CORE-004

The companion reads visible CalendarContract instances, examines local alert and default-method reminder rows, and sends changes through the PebbleKit 2 bound-service API. The PBW declares the companion package, io.github.yrodiere.eventalarm, and the companion selects the official Pebble mobile app. The install permission identifies the companion that may exchange messages. Watch-side AppMessage still carries reminder updates and persistence acknowledgements. It scans instances up to 31 days ahead and caches deadlines up to 24 hours ahead. A content-triggered Android job refreshes on provider changes. A periodic job and a manual sync also reconcile. Android controls job execution timing.

Each occurrence receives a locally persisted numeric ID. Recurring exceptions use the original series and occurrence time when available. Each watch update carries the occurrence ID, reminder deadline, event start and title. The phone records a pending change before sending and advances its saved schedule after the watch echoes the request ID. This allows a lost reply to be retried or a subsequently deleted pending reminder to be cancelled. Cancellations precede additions. A phone probe attempts delivery to the open watchapp first. When that fails, the companion requests a launch and retries the probe. A phone-launched watchapp closes after the exchange or 15 seconds of inactivity unless an alarm has taken over. Individual messages are acknowledged independently. The batch is not atomic.

## Due-time delivery for CORE-010 (deferred until after the MVP)

Keep advance sync as the primary path so cached reminders can ring offline. Listen for the calendar provider’s `CalendarContract.ACTION_EVENT_REMINDER` as a second delivery opportunity. On receipt, query the provider for currently due, eligible reminders. Reuse the occurrence ID, original deadline and PebbleKit 2 acknowledgement path from advance sync so a repeated broadcast or concurrent sync respects the watch’s persisted reminder state. Delivery depends on the provider having the event, Android delivering the broadcast, and the watch being reachable. [Android CalendarContract](https://developer.android.com/reference/android/provider/CalendarContract#ACTION_EVENT_REMINDER)

Verify with a connected watch showing its watchface and the phone in deep Doze. Add an event whose reminder is due in 15 minutes, confirm the watch has not cached it, and let the provider emit the real due-time broadcast. Record the scheduled deadline, broadcast receipt and watch alarm time. Repeat with the reminder already cached and check that it rings only once. Repeat with an excluded event and check that the watchface stays visible.

## Alarm layout for CORE-007

Use the SDK action bar for the Up and Down icons. Reserve `ACTION_BAR_WIDTH` for the current model, put “All day” before the date, and measure the title against the available text frame before falling back to the smaller bold font. The ring screen keeps its own text layers for the event and subsequent reminder times. [SDK ActionBarLayer](https://developer.repebble.com/docs/c/User_Interface/Layers/ActionBarLayer/)

See the [paired-emulator verification report](verification-2026-12-30.md) for action-bar layouts, calendar edits in deep idle, and native Timeline delivery while the watchface remains visible.


## Companion battery exemption for CORE-012

Ask Android for the companion package’s exemption using `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` when the activity enters the foreground. Read `PowerManager.isIgnoringBatteryOptimizations` on return to the activity and when displaying Settings. The system owns the decision. Keep the automatic prompt to one per foreground visit, including across rotation and return from the prompt. After denial, leave the retry action available.

Assume the official Pebble app manages its own exemption. In the paired emulator, exempting the companion allowed its calendar job to run during forced deep idle. The watch acknowledged the edited reminder during idle when both apps were exempt. CORE-010 remains a separate, deferred delivery path. [Battery-exemption controls](verification-2026-12-30.md#battery-exemption-controls)
